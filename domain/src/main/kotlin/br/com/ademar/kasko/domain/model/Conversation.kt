package br.com.ademar.kasko.domain.model

enum class AssistantMode { ONLINE_CLOUD, OFFLINE_EDGE }

enum class Role { USER, ASSISTANT }

data class ChatMessage(
    val id: Long = 0,
    val role: Role,
    val text: String,
    /** Epoch em milissegundos (10.1). */
    val timestampMillis: Long,
    /** Modo de origem da mensagem. */
    val mode: AssistantMode,
)

sealed interface AssistantReply {
    val mode: AssistantMode

    data class Text(
        /** Já sanitizado, com Fallback_Notice se aplicável. */
        val spokenText: String,
        override val mode: AssistantMode,
        val notices: Set<ReplyNotice> = emptySet(),
    ) : AssistantReply

    /** Resposta vazia, com erro ou cancelada: não é falada nem persistida (1.8 / 4.8). */
    data class Empty(override val mode: AssistantMode) : AssistantReply
}

enum class ReplyNotice {
    FALLBACK_NOTICE_INCLUDED,
    API_KEY_MISSING_SHORTCUT,   // 5.6
    API_KEY_INVALID_WARNING,    // 5.7
    API_KEY_RESET_REQUIRED,     // 16.10
    SECURE_CONNECTION_FAILED,   // 16.5
    PRIVACY_CONSENT_REQUIRED,   // 16.8
    MODEL_MANAGEMENT_SHORTCUT,  // 6.13
    MODEL_LOAD_FAILED,          // 15.8
    ACTION_NOT_COMPLETED,       // 5.9
}

/** Causas que disparam o fallback da nuvem para o modelo local (6.6). */
enum class FallbackCause { NO_NETWORK, MISSING_KEY, INVALID_KEY, TIMEOUT, IO, SSL, HTTP_429, HTTP_500, HTTP_503 }

/** Estados do State_Indicator (13.2). */
enum class VoiceState { IDLE, LISTENING, PROCESSING, LOADING_MODEL, SPEAKING }
