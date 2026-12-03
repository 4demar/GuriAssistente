package br.com.ademar.kasko.presentation.settings.voice

import androidx.annotation.StringRes
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.permission.AppPermission

/** Mensagens únicas da tela; a UI exibe e chama [VoiceSettingsViewModel.onMessageShown]. */
enum class VoiceSettingsMessage(@param:StringRes val textRes: Int) {
    /** 3.7: sem microfone, a palavra de ativação fica desligada. */
    MICROPHONE_REQUIRED(R.string.voice_settings_microphone_required),

    /** Sem notificação (Android 13+), a escuta em segundo plano fica desligada (14.1). */
    NOTIFICATIONS_REQUIRED(R.string.voice_settings_notifications_required),
    OPERATION_FAILED(R.string.voice_settings_operation_failed),
}

/**
 * Estado da tela de voz (design, "ViewModels e estados de UI").
 *
 * - [wakeWordEnabled] e [backgroundListeningEnabled] refletem o valor salvo (3.5).
 * - [busy]: pedido de permissão ou gravação em andamento; os alternadores ficam desabilitados.
 * - [permanentlyDeniedPermission]: a UI mostra `permanentlyDeniedMessageRes` com o atalho
 *   `appSettingsIntent` (14.4) e chama [VoiceSettingsViewModel.onPermanentlyDeniedShown].
 */
data class VoiceSettingsUiState(
    val wakeWordEnabled: Boolean = false,
    val backgroundListeningEnabled: Boolean = false,
    val busy: Boolean = false,
    val message: VoiceSettingsMessage? = null,
    val permanentlyDeniedPermission: AppPermission? = null,
)
