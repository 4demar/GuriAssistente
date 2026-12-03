package br.com.ademar.kasko.domain.voice

import kotlinx.coroutines.flow.StateFlow

/** Síntese de voz em pt-BR, preferindo voz masculina (Requisito 4). */
interface TtsEngine {
    val state: StateFlow<TtsState>
    suspend fun initialize(): TtsInitResult
    fun speak(text: String, utteranceId: String)

    /** Barge-in, em até 200 ms. */
    fun stop()
}

/** Descrição de voz independente do Android, usada pelo MaleVoiceSelector. */
data class VoiceInfo(
    val name: String,
    /** Tag BCP 47, ex.: "pt-BR". */
    val locale: String,
    val features: Set<String> = emptySet(),
    val isNetworkRequired: Boolean = false,
)

sealed interface TtsState {
    data object Initializing : TtsState
    data class Ready(val voice: VoiceInfo) : TtsState
    data class Speaking(val utteranceId: String) : TtsState
    data class Error(val message: String) : TtsState

    /** Nenhuma voz pt-BR instalada (4.3). */
    data object NoPtBrVoice : TtsState
}

sealed interface TtsInitResult {
    /** `isMale` é false quando foi usada a voz pt-BR padrão por falta de masculina (4.2). */
    data class Ready(val voice: VoiceInfo, val isMale: Boolean) : TtsInitResult
    data object NoPtBrVoice : TtsInitResult
    data class Failed(val message: String) : TtsInitResult
}
