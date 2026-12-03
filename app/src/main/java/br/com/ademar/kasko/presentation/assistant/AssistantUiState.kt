package br.com.ademar.kasko.presentation.assistant

import androidx.annotation.StringRes
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.VoiceState

/** Mensagem exibida na lista da conversa (13.5). */
data class ChatMessageUi(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val mode: AssistantMode,
)

/** Motivo de o botão de microfone estar desabilitado (2.5, 2.9). */
enum class MicDisabledReason { PERMISSION, UNAVAILABLE }

/**
 * Mensagens únicas (≤ 80 caracteres). A UI exibe por pelo menos [MIN_VISIBLE_MILLIS] e então
 * chama [AssistantViewModel.onMessageShown] (2.4).
 */
enum class AssistantMessage(@param:StringRes val textRes: Int) {
    NOT_UNDERSTOOD(R.string.assistant_msg_not_understood),
    STT_UNAVAILABLE(R.string.assistant_msg_stt_unavailable),
    MIC_REQUIRED(R.string.assistant_msg_mic_required),
    TTS_UNAVAILABLE(R.string.assistant_msg_tts_unavailable),
    API_KEY_INVALID(R.string.assistant_msg_api_key_invalid),
    API_KEY_RESET(R.string.assistant_msg_api_key_reset),
    SECURE_CONNECTION_FAILED(R.string.assistant_msg_secure_connection_failed),
    MODEL_LOAD_FAILED(R.string.assistant_msg_model_load_failed),
    ACTION_NOT_COMPLETED(R.string.assistant_msg_action_not_completed),
    GENERIC_ERROR(R.string.assistant_msg_generic_error),
    ;

    companion object {
        const val MIN_VISIBLE_MILLIS = 3_000L
    }
}

/** Atalhos exibidos junto à resposta; a UI navega e chama [AssistantViewModel.onShortcutHandled]. */
enum class UiShortcut { API_KEY, MODEL_MANAGEMENT, INSTALL_TTS_DATA, APP_SETTINGS }

/**
 * Estado da tela do assistente (design, "ViewModels e estados de UI").
 *
 * - [message], [shortcut] e [focusTextInput] são eventos únicos consumidos pela UI.
 * - [pendingConfirmation] não nulo → diálogo de confirmação de ligação (16.11, 16.12).
 */
data class AssistantUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val mode: AssistantMode = AssistantMode.ONLINE_CLOUD,
    val messages: List<ChatMessageUi> = emptyList(),
    val partialTranscript: String? = null,
    val inputText: String = "",
    val micEnabled: Boolean = true,
    val micDisabledReason: MicDisabledReason? = null,
    val message: AssistantMessage? = null,
    val shortcut: UiShortcut? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val showPrivacyNotice: Boolean = false,
    val focusTextInput: Boolean = false,
) {
    /** Um pedido por vez: envio bloqueado em PROCESSING/LOADING_MODEL (design, "Exclusão mútua"). */
    val sendEnabled: Boolean
        get() = voiceState != VoiceState.PROCESSING && voiceState != VoiceState.LOADING_MODEL

    /** Estado vazio da conversa (13.6). */
    val isConversationEmpty: Boolean get() = messages.isEmpty()

    companion object {
        /** Limite do campo de texto (2.7). */
        const val MAX_INPUT_LENGTH = 500
    }
}

/** Efeito de um conjunto de [ReplyNotice] na tela. */
internal data class NoticeEffects(
    val message: AssistantMessage? = null,
    val shortcut: UiShortcut? = null,
    val showPrivacyNotice: Boolean = false,
)

/**
 * Converte avisos da resposta em mensagem, atalho e aviso de privacidade. Com vários avisos, vale
 * a primeira mensagem e o primeiro atalho na ordem de prioridade abaixo. FALLBACK_NOTICE_INCLUDED
 * não gera efeito: o texto já vem com o aviso de fallback (6.8).
 */
internal fun Set<ReplyNotice>.toEffects(): NoticeEffects {
    val message = when {
        ReplyNotice.API_KEY_RESET_REQUIRED in this -> AssistantMessage.API_KEY_RESET          // 16.10
        ReplyNotice.API_KEY_INVALID_WARNING in this -> AssistantMessage.API_KEY_INVALID       // 5.7
        ReplyNotice.SECURE_CONNECTION_FAILED in this -> AssistantMessage.SECURE_CONNECTION_FAILED
        ReplyNotice.MODEL_LOAD_FAILED in this -> AssistantMessage.MODEL_LOAD_FAILED
        ReplyNotice.ACTION_NOT_COMPLETED in this -> AssistantMessage.ACTION_NOT_COMPLETED     // 5.9
        else -> null
    }
    val shortcut = when {
        ReplyNotice.API_KEY_RESET_REQUIRED in this ||
            ReplyNotice.API_KEY_INVALID_WARNING in this ||
            ReplyNotice.API_KEY_MISSING_SHORTCUT in this -> UiShortcut.API_KEY                // 5.6, 5.7
        ReplyNotice.MODEL_MANAGEMENT_SHORTCUT in this ||
            ReplyNotice.MODEL_LOAD_FAILED in this -> UiShortcut.MODEL_MANAGEMENT              // 6.13
        else -> null
    }
    return NoticeEffects(message, shortcut, ReplyNotice.PRIVACY_CONSENT_REQUIRED in this) // 16.8
}
