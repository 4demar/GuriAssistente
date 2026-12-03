package br.com.ademar.kasko.voice.wakeword

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.voice.WakePhrase
import br.com.ademar.kasko.domain.voice.WakeWordControl
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * [WakeWordDetector] baseado em um [SpeechRecognizer] próprio, em laço contínuo (pt-BR,
 * resultados parciais), com [WakePhraseMatcher] sobre parciais e finais (3.1).
 *
 * Fluxo:
 * - [start] inicia o laço; após resultados ou erros o reconhecimento é reiniciado, com
 *   backoff exponencial para erros do reconhecedor.
 * - Ao detectar uma frase, o detector se pausa sozinho (libera o microfone para o STT de
 *   comando, 3.2), toca um bipe de 150 ms (3.3) e emite em [detections].
 * - O consumidor chama [resume] quando a captura do comando termina, inclusive quando ela
 *   expira por 5 s sem fala (3.8), e [pause] antes de qualquer outra captura de comando.
 * - [stop] cancela e destrói o reconhecedor de forma síncrona no main thread, liberando o
 *   microfone bem antes de 1 s (3.6).
 *
 * Todas as chamadas ao [SpeechRecognizer] acontecem no main thread. Os métodos públicos
 * podem ser chamados de qualquer thread.
 */
class SpeechWakeWordDetector(
    context: Context,
    private val logger: SafeLogger,
) : WakeWordDetector, WakeWordControl {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _detections = MutableSharedFlow<WakePhrase>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val detections: Flow<WakePhrase> = _detections.asSharedFlow()

    // Estado acessado apenas no main thread.
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var paused = false
    private var listening = false
    private var backoffMs = INITIAL_BACKOFF_MS

    /** Incrementado a cada sessão; descarta callbacks atrasados de sessões anteriores. */
    private var session = 0

    private var toneGenerator: ToneGenerator? = null

    private val listenRunnable = Runnable { startListening() }
    private val releaseToneRunnable = Runnable { releaseTone() }

    override fun start() = onMain {
        if (running) return@onMain
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            logger.w(TAG, "Reconhecimento de fala indisponível; palavra de ativação não iniciada")
            return@onMain
        }
        running = true
        paused = false
        backoffMs = INITIAL_BACKOFF_MS
        logger.i(TAG, "Escuta da palavra de ativação iniciada")
        startListening()
    }

    override fun stop() = onMain(urgent = true) {
        if (!running && recognizer == null) return@onMain
        running = false
        paused = false
        mainHandler.removeCallbacks(listenRunnable)
        destroyRecognizer()
        logger.i(TAG, "Escuta da palavra de ativação parada; microfone liberado")
    }

    /** Suspende a escuta enquanto o STT de comando captura a fala (3.1). */
    override fun pause() = onMain(urgent = true) {
        if (paused) return@onMain
        paused = true
        mainHandler.removeCallbacks(listenRunnable)
        cancelListening()
        logger.d(TAG, "Escuta da palavra de ativação pausada")
    }

    /** Retoma a escuta após a captura do comando (inclusive após 5 s sem fala, 3.8). */
    override fun resume() = onMain {
        if (!paused) return@onMain
        paused = false
        if (!running) return@onMain
        backoffMs = INITIAL_BACKOFF_MS
        logger.d(TAG, "Escuta da palavra de ativação retomada")
        scheduleListening(0L)
    }

    private fun startListening() {
        if (!running || paused || listening) return
        val sr = recognizer ?: createRecognizer() ?: run {
            scheduleRetryAfterError()
            return
        }
        val current = ++session
        sr.setRecognitionListener(Listener(current))
        try {
            sr.startListening(buildIntent())
            listening = true
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao iniciar o reconhecimento da palavra de ativação", e)
            destroyRecognizer()
            scheduleRetryAfterError()
        }
    }

    private fun createRecognizer(): SpeechRecognizer? = try {
        SpeechRecognizer.createSpeechRecognizer(appContext).also { recognizer = it }
    } catch (e: RuntimeException) {
        logger.w(TAG, "Falha ao criar o SpeechRecognizer da palavra de ativação", e)
        null
    }

    private fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RESULTS)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
    }

    private fun cancelListening() {
        session++
        listening = false
        try {
            recognizer?.cancel()
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao cancelar o reconhecimento da palavra de ativação", e)
        }
    }

    private fun destroyRecognizer() {
        cancelListening()
        try {
            recognizer?.destroy()
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao destruir o SpeechRecognizer da palavra de ativação", e)
        }
        recognizer = null
    }

    private fun scheduleListening(delayMs: Long) {
        mainHandler.removeCallbacks(listenRunnable)
        if (running && !paused) mainHandler.postDelayed(listenRunnable, delayMs)
    }

    private fun scheduleRetryAfterError() {
        val delay = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        scheduleListening(delay)
    }

    private fun handleCandidates(bundle: Bundle?, isFinal: Boolean): Boolean {
        val candidates = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (candidates.isEmpty()) return false
        val phrase = WakePhraseMatcher.matchAny(candidates)
        if (phrase == null) {
            if (isFinal) logger.d(TAG, "Resultado sem frase de ativação", sensitive = candidates.first())
            return false
        }
        onDetected(phrase)
        return true
    }

    private fun onDetected(phrase: WakePhrase) {
        // Pausa antes de emitir para que o microfone esteja livre quando o STT de comando abrir.
        paused = true
        mainHandler.removeCallbacks(listenRunnable)
        cancelListening()
        backoffMs = INITIAL_BACKOFF_MS
        logger.i(TAG, "Frase de ativação detectada: ${phrase.name}")
        playBeep()
        _detections.tryEmit(phrase)
    }

    private fun playBeep() {
        try {
            val tone = toneGenerator ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, BEEP_VOLUME)
                .also { toneGenerator = it }
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_DURATION_MS)
            mainHandler.removeCallbacks(releaseToneRunnable)
            mainHandler.postDelayed(releaseToneRunnable, TONE_RELEASE_DELAY_MS)
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao tocar o bipe da palavra de ativação", e)
            releaseTone()
        }
    }

    private fun releaseTone() {
        toneGenerator?.release()
        toneGenerator = null
    }

    private fun onMain(urgent: Boolean = false, block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else if (urgent) {
            mainHandler.postAtFrontOfQueue(block)
        } else {
            mainHandler.post(block)
        }
    }

    private inner class Listener(private val id: Int) : RecognitionListener {

        private val isCurrent get() = id == session && running && !paused

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (!isCurrent) return
            handleCandidates(partialResults, isFinal = false)
        }

        override fun onResults(results: Bundle?) {
            if (!isCurrent) return
            listening = false
            if (handleCandidates(results, isFinal = true)) return
            backoffMs = INITIAL_BACKOFF_MS
            scheduleListening(RESTART_DELAY_MS)
        }

        override fun onError(error: Int) {
            if (!isCurrent) return
            listening = false
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Silêncio ou fala sem resultado: comportamento normal do laço.
                    backoffMs = INITIAL_BACKOFF_MS
                    scheduleListening(RESTART_DELAY_MS)
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    logger.w(TAG, "Sem permissão de microfone; palavra de ativação parada")
                    running = false
                    destroyRecognizer()
                }

                else -> {
                    logger.w(TAG, "Erro no reconhecimento da palavra de ativação: código $error")
                    // Recria o reconhecedor (ex.: ERROR_RECOGNIZER_BUSY, ERROR_CLIENT).
                    destroyRecognizer()
                    scheduleRetryAfterError()
                }
            }
        }
    }

    private companion object {
        const val TAG = "WakeWord"
        const val LANGUAGE = "pt-BR"
        const val MAX_RESULTS = 3
        const val RESTART_DELAY_MS = 100L
        const val INITIAL_BACKOFF_MS = 500L
        const val MAX_BACKOFF_MS = 8_000L
        const val BEEP_DURATION_MS = 150
        const val BEEP_VOLUME = 80
        const val TONE_RELEASE_DELAY_MS = 300L
    }
}
