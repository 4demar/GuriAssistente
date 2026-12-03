package br.com.ademar.kasko.voice.stt

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.voice.SttEngine
import br.com.ademar.kasko.domain.voice.SttErrorType
import br.com.ademar.kasko.domain.voice.SttEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * [SttEngine] sobre o [SpeechRecognizer] do Android (Requisito 2).
 *
 * - Idioma `pt-BR` e resultados parciais habilitados (2.1, 2.3).
 * - `preferOffline = true` (modo `OFFLINE_EDGE`): em API 31+ usa
 *   [SpeechRecognizer.createOnDeviceSpeechRecognizer], que não envia áudio por rede (2.6); se o
 *   reconhecimento no dispositivo não estiver disponível, emite `Error(UNAVAILABLE)` (2.5). Em
 *   API 29–30 não há como garantir o modo local: usa `EXTRA_PREFER_OFFLINE` como melhor esforço.
 * - Cada sessão termina com exatamente um evento terminal (`Final` ou `Error`) seguido de `End`.
 *   [cancel] encerra a sessão sem `Final`, emitindo só `End` (2.8).
 * - Toda chamada ao [SpeechRecognizer] acontece no main thread, exigência da API; os métodos
 *   públicos podem ser chamados de qualquer thread.
 *
 * O texto reconhecido só vai para o log como dado sensível (descartado em release, 16.2).
 */
class AndroidSttEngine(
    context: Context,
    private val logger: SafeLogger,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) : SttEngine {

    private val appContext: Context = context.applicationContext

    private val _events = MutableSharedFlow<SttEvent>(
        extraBufferCapacity = EVENT_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<SttEvent> = _events.asSharedFlow()

    // Estado acessado apenas no main thread.
    private var recognizer: SpeechRecognizer? = null
    private var sessionId = 0

    /** Idiomas instalados no reconhecedor local, por locale consultado (API 33+). */
    private val onDeviceSupport = ConcurrentHashMap<String, Boolean>()
    private val pendingSupportChecks = ConcurrentHashMap.newKeySet<String>()

    override fun isRecognitionAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun isOnDeviceAvailable(locale: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        val cached = onDeviceSupport[locale]
        if (cached != null) return cached
        // Consulta assíncrona; até a resposta, assume disponível. Se o idioma faltar, o
        // reconhecedor local reporta ERROR_LANGUAGE_* e a sessão termina com UNAVAILABLE.
        runOnMain { requestOnDeviceSupport(locale) }
        return true
    }

    override fun start(preferOffline: Boolean, completeSilenceMillis: Long?) {
        runOnMain { startOnMain(preferOffline, completeSilenceMillis) }
    }

    override fun stop() {
        runOnMain { recognizer?.stopListening() }
    }

    override fun cancel() {
        runOnMain {
            if (recognizer != null) {
                logger.i(TAG, "Reconhecimento cancelado")
                finishSession()
                emit(SttEvent.End)
            }
        }
    }

    @MainThread
    private fun startOnMain(preferOffline: Boolean, completeSilenceMillis: Long?) {
        // Uma sessão por vez: uma nova chamada descarta a anterior sem eventos dela.
        releaseRecognizer()

        if (!isRecognitionAvailable()) {
            failBeforeStart(SttErrorType.UNAVAILABLE, "Serviço de reconhecimento indisponível")
            return
        }
        val useOnDevice = preferOffline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (useOnDevice && !isOnDeviceAvailable(LOCALE)) {
            failBeforeStart(SttErrorType.UNAVAILABLE, "Reconhecimento no dispositivo indisponível")
            return
        }

        val created = try {
            if (useOnDevice) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        } catch (e: RuntimeException) {
            logger.e(TAG, "Falha ao criar o reconhecedor", e)
            failBeforeStart(SttErrorType.SERVICE, "Reconhecedor não criado")
            return
        }

        val id = ++sessionId
        recognizer = created
        created.setRecognitionListener(Listener(id))
        try {
            created.startListening(buildIntent(preferOffline, completeSilenceMillis))
            logger.i(TAG, "Reconhecimento iniciado (onDevice=$useOnDevice, preferOffline=$preferOffline)")
        } catch (e: RuntimeException) {
            logger.e(TAG, "Falha ao iniciar o reconhecimento", e)
            finishSession()
            emit(SttEvent.Error(SttErrorType.SERVICE))
            emit(SttEvent.End)
        }
    }

    private fun buildIntent(preferOffline: Boolean, completeSilenceMillis: Long?): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, LOCALE)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (completeSilenceMillis != null) {
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    completeSilenceMillis,
                )
            }
        }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @MainThread
    private fun requestOnDeviceSupport(locale: String) {
        if (!pendingSupportChecks.add(locale)) return
        val checker = try {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } catch (e: RuntimeException) {
            logger.w(TAG, "Não foi possível consultar idiomas no dispositivo", e)
            pendingSupportChecks.remove(locale)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
        checker.checkRecognitionSupport(
            intent,
            { runnable -> mainHandler.post(runnable) },
            object : RecognitionSupportCallback {
                override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                    val installed = containsLocale(recognitionSupport.installedOnDeviceLanguages, locale)
                    onDeviceSupport[locale] = installed
                    logger.i(TAG, "Suporte no dispositivo para $locale: $installed")
                    done()
                }

                override fun onError(error: Int) {
                    // Sem resposta conclusiva: não guarda cache para tentar de novo depois.
                    logger.w(TAG, "Consulta de suporte no dispositivo falhou (código $error)")
                    done()
                }

                private fun done() {
                    pendingSupportChecks.remove(locale)
                    checker.destroy()
                }
            },
        )
    }

    @MainThread
    private fun failBeforeStart(type: SttErrorType, message: String) {
        logger.w(TAG, message)
        emit(SttEvent.Error(type))
        emit(SttEvent.End)
    }

    /** Invalida callbacks pendentes da sessão atual e libera o reconhecedor. */
    @MainThread
    private fun finishSession() {
        sessionId++
        releaseRecognizer()
    }

    @MainThread
    private fun releaseRecognizer() {
        val current = recognizer ?: return
        recognizer = null
        try {
            current.cancel()
            current.destroy()
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao liberar o reconhecedor", e)
        }
    }

    private fun emit(event: SttEvent) {
        _events.tryEmit(event)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == mainHandler.looper) block() else mainHandler.post(block)
    }

    /** Ouvinte ligado a uma sessão; ignora callbacks de sessões já encerradas. */
    private inner class Listener(private val id: Int) : RecognitionListener {

        private val isCurrent: Boolean get() = id == sessionId && recognizer != null

        override fun onReadyForSpeech(params: Bundle?) {
            if (isCurrent) emit(SttEvent.Ready)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!isCurrent) return
            val text = partialResults.firstResult() ?: return
            if (text.isNotBlank()) emit(SttEvent.Partial(text))
        }

        override fun onResults(results: Bundle?) {
            if (!isCurrent) return
            val text = results.firstResult().orEmpty()
            logger.d(TAG, "Resultado final recebido", sensitive = text)
            finishSession()
            // Texto vazio segue como Final(""); quem consome trata como "sem correspondência" (2.2).
            emit(SttEvent.Final(text))
            emit(SttEvent.End)
        }

        override fun onError(error: Int) {
            if (!isCurrent) return
            val type = mapSpeechRecognizerError(error)
            logger.w(TAG, "Erro de reconhecimento (código $error -> $type)")
            finishSession()
            emit(SttEvent.Error(type))
            emit(SttEvent.End)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private companion object {
        const val TAG = "AndroidSttEngine"
        const val LOCALE = "pt-BR"
        const val EVENT_BUFFER = 64
    }
}
