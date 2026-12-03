package br.com.ademar.kasko.voice.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.voice.TtsEngine
import br.com.ademar.kasko.domain.voice.TtsInitResult
import br.com.ademar.kasko.domain.voice.TtsState
import br.com.ademar.kasko.domain.voice.VoiceInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TtsEngine] sobre `android.speech.tts.TextToSpeech` (Requisito 4).
 *
 * A voz é escolhida pelo [MaleVoiceSelector]. `speak` usa `QUEUE_FLUSH`, descartando qualquer
 * fala em andamento, e `stop` chama `TextToSpeech.stop()`, que interrompe a fala e esvazia a
 * fila de forma síncrona, atendendo o barge-in em até 200 ms (4.5, 4.6).
 */
@Singleton
class AndroidTtsEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val logger: SafeLogger,
    private val dispatchers: DispatcherProvider,
) : TtsEngine {

    private val selector = MaleVoiceSelector()
    private val initMutex = Mutex()

    private val _state = MutableStateFlow<TtsState>(TtsState.Initializing)
    override val state: StateFlow<TtsState> = _state.asStateFlow()

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var voice: VoiceInfo? = null
    private var initResult: TtsInitResult? = null

    override suspend fun initialize(): TtsInitResult = initMutex.withLock {
        initResult?.takeIf { it is TtsInitResult.Ready }?.let { return it }
        _state.value = TtsState.Initializing
        // TextToSpeech é criado e configurado no main thread; o callback de init chega nele.
        val result = withContext(dispatchers.main) { createAndConfigure() }
        initResult = result
        result
    }

    private suspend fun createAndConfigure(): TtsInitResult {
        val status = CompletableDeferred<Int>()
        val engine = TextToSpeech(context) { status.complete(it) }
        val initStatus = withTimeoutOrNull(INIT_TIMEOUT_MS) { status.await() }
        if (initStatus != TextToSpeech.SUCCESS) {
            engine.shutdown()
            return fail("Falha ao inicializar o TTS (status=$initStatus)")
        }

        val installed: Map<String, Voice> = runCatching { engine.voices.orEmpty() }
            .getOrElse { error ->
                logger.w(TAG, "Não foi possível listar as vozes do TTS", error)
                emptySet()
            }
            .associateBy { it.name }
        val default = runCatching { engine.defaultVoice ?: engine.voice }.getOrNull()

        val selection = selector.select(
            voices = installed.values.map { it.toVoiceInfo() },
            defaultVoice = default?.toVoiceInfo(),
        )
        val chosen = when (selection) {
            is VoiceSelection.Male -> selection.voice
            is VoiceSelection.DefaultFallback -> {
                logger.w(TAG, "Voz masculina pt-BR não encontrada; usando a voz pt-BR padrão ${selection.voice.name}")
                selection.voice
            }
            VoiceSelection.NoPtBrVoice -> {
                // Alguns motores não listam a voz em `voices`, mas aceitam o idioma direto.
                val byLanguage = languageFallback(engine)
                if (byLanguage == null) {
                    logger.w(TAG, "Nenhuma voz pt-BR instalada; respostas apenas em texto")
                    engine.shutdown()
                    _state.value = TtsState.NoPtBrVoice
                    return TtsInitResult.NoPtBrVoice
                }
                return finishSetup(engine, byLanguage, isMale = false)
            }
        }

        val androidVoice = installed[chosen.name] ?: default?.takeIf { it.name == chosen.name }
        val setResult = androidVoice?.let { engine.setVoice(it) } ?: TextToSpeech.ERROR
        if (setResult != TextToSpeech.SUCCESS) {
            engine.shutdown()
            return fail("Falha ao definir a voz ${chosen.name} no TTS")
        }

        return finishSetup(engine, chosen, isMale = selection is VoiceSelection.Male)
    }

    /** Usa `setLanguage(pt-BR)` quando a lista de vozes não traz pt-BR; `null` se o idioma não tem dados. */
    private fun languageFallback(engine: TextToSpeech): VoiceInfo? {
        val result = runCatching { engine.setLanguage(PT_BR) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result < TextToSpeech.LANG_COUNTRY_AVAILABLE) return null // inclui LANG_MISSING_DATA
        val current = runCatching { engine.voice }.getOrNull()
        return current?.toVoiceInfo()?.takeIf { MaleVoiceSelector.isPtBr(it.locale) }
            ?: VoiceInfo(name = PT_BR.toLanguageTag(), locale = "pt-BR", features = emptySet(), isNetworkRequired = false)
    }

    private fun finishSetup(engine: TextToSpeech, chosen: VoiceInfo, isMale: Boolean): TtsInitResult {
        engine.setOnUtteranceProgressListener(ProgressListener())
        tts = engine
        voice = chosen
        _state.value = TtsState.Ready(chosen)
        logger.i(TAG, "TTS pronto com a voz ${chosen.name}")
        return TtsInitResult.Ready(chosen, isMale = isMale)
    }

    override fun speak(text: String, utteranceId: String) {
        // Texto vazio ou só com espaços não gera fala (4.8).
        if (text.isBlank()) return
        val engine = tts
        if (engine == null || voice == null) {
            logger.w(TAG, "speak ignorado: TTS indisponível (estado=${_state.value::class.simpleName})")
            return
        }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            reportError("Falha ao iniciar a fala (código=$result)")
        }
    }

    override fun stop() {
        val engine = tts ?: return
        engine.stop()
        voice?.let { current -> _state.update { if (it is TtsState.Speaking) TtsState.Ready(current) else it } }
    }

    /** Libera o motor nativo. Depois disso é preciso chamar [initialize] de novo. */
    fun shutdown() {
        tts?.let {
            it.stop()
            it.shutdown()
        }
        tts = null
        voice = null
        initResult = null
        _state.value = TtsState.Initializing
    }

    private fun fail(message: String): TtsInitResult {
        logger.e(TAG, message)
        _state.value = TtsState.Error(message)
        return TtsInitResult.Failed(message)
    }

    private fun reportError(message: String) {
        logger.e(TAG, message)
        _state.value = TtsState.Error(message)
    }

    private inner class ProgressListener : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) {
            _state.value = TtsState.Speaking(utteranceId)
        }

        override fun onDone(utteranceId: String) = backToReady(utteranceId)

        override fun onStop(utteranceId: String, interrupted: Boolean) = backToReady(utteranceId)

        @Deprecated("Substituído por onError(String, Int)")
        override fun onError(utteranceId: String) {
            reportError("Erro durante a fala")
        }

        override fun onError(utteranceId: String, errorCode: Int) {
            reportError("Erro durante a fala (código=$errorCode)")
        }

        private fun backToReady(utteranceId: String) {
            val current = voice ?: return
            _state.update { state ->
                if (state is TtsState.Speaking && state.utteranceId == utteranceId) TtsState.Ready(current) else state
            }
        }
    }

    private companion object {
        const val TAG = "KaskoTts"
        const val INIT_TIMEOUT_MS = 5_000L
        val PT_BR: Locale = Locale.forLanguageTag("pt-BR")
    }
}

/** Converte a voz do Android para o modelo do domínio. */
internal fun Voice.toVoiceInfo(): VoiceInfo = VoiceInfo(
    name = name,
    // language/country em vez de toLanguageTag(): motores que usam ISO3 ("por"/"BRA") perderiam o país.
    locale = listOf(locale.language, locale.country).filter { it.isNotEmpty() }.joinToString("-"),
    features = features.orEmpty(),
    isNetworkRequired = isNetworkConnectionRequired,
)
