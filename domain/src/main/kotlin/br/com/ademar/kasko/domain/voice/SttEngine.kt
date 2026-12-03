package br.com.ademar.kasko.domain.voice

import kotlinx.coroutines.flow.Flow

/** Reconhecimento de fala em pt-BR (Requisito 2). */
interface SttEngine {
    val events: Flow<SttEvent>
    fun isRecognitionAvailable(): Boolean
    fun isOnDeviceAvailable(locale: String = "pt-BR"): Boolean
    fun start(preferOffline: Boolean, completeSilenceMillis: Long? = null)
    fun stop()
    fun cancel()
}

sealed interface SttEvent {
    data object Ready : SttEvent
    data class Partial(val text: String) : SttEvent
    data class Final(val text: String) : SttEvent
    data class Error(val type: SttErrorType) : SttEvent
    data object End : SttEvent
}

enum class SttErrorType { NO_MATCH, SPEECH_TIMEOUT, SERVICE, PERMISSION, UNAVAILABLE }
