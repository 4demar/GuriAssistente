package br.com.ademar.kasko.presentation.permissions

import androidx.annotation.StringRes
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.permission.AppPermission

/**
 * Explicação exibida antes da caixa de diálogo do sistema (14.2).
 *
 * O `PermissionRationaleDialog` (tarefa 17.2) mostra [titleRes] (nome do recurso) e
 * [messageRes] (motivo), com os botões [continueRes] ("Continuar") e [notNowRes] ("Agora não").
 * O título e a mensagem juntos têm no máximo [MAX_LENGTH] caracteres (verificado em teste).
 */
data class PermissionRationale(
    val permission: AppPermission,
    @param:StringRes val titleRes: Int,
    @param:StringRes val messageRes: Int,
    @param:StringRes val continueRes: Int = R.string.permission_action_continue,
    @param:StringRes val notNowRes: Int = R.string.permission_action_not_now,
) {
    companion object {
        const val MAX_LENGTH = 200

        fun of(permission: AppPermission): PermissionRationale = when (permission) {
            AppPermission.RECORD_AUDIO -> PermissionRationale(
                permission, R.string.permission_rationale_record_audio_title, R.string.permission_rationale_record_audio,
            )
            AppPermission.CALL_PHONE -> PermissionRationale(
                permission, R.string.permission_rationale_call_phone_title, R.string.permission_rationale_call_phone,
            )
            AppPermission.READ_CONTACTS -> PermissionRationale(
                permission, R.string.permission_rationale_read_contacts_title, R.string.permission_rationale_read_contacts,
            )
            AppPermission.POST_NOTIFICATIONS -> PermissionRationale(
                permission,
                R.string.permission_rationale_post_notifications_title,
                R.string.permission_rationale_post_notifications,
            )
        }
    }
}

/**
 * Mensagem de negação permanente (14.4): diz qual permissão está negada; a UI acompanha
 * com o botão [R.string.permission_open_settings], que abre [appSettingsIntent].
 */
@StringRes
fun permanentlyDeniedMessageRes(permission: AppPermission): Int = when (permission) {
    AppPermission.RECORD_AUDIO -> R.string.permission_permanently_denied_record_audio
    AppPermission.CALL_PHONE -> R.string.permission_permanently_denied_call_phone
    AppPermission.READ_CONTACTS -> R.string.permission_permanently_denied_read_contacts
    AppPermission.POST_NOTIFICATIONS -> R.string.permission_permanently_denied_post_notifications
}
