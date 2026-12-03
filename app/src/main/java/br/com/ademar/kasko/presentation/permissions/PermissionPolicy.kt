package br.com.ademar.kasko.presentation.permissions

import android.Manifest
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionStatus

/**
 * Regras puras de permissão (Requisito 14), sem dependência de Activity ou Context.
 *
 * "Negada permanentemente" não é informada diretamente pelo Android. A regra usada aqui:
 * depois de um pedido negado, se o sistema não quer mais mostrar a justificativa
 * (`shouldShowRequestPermissionRationale == false`) e o pedido não era o primeiro (o app já
 * tinha pedido antes ou o sistema mostrava a justificativa antes do pedido), o sistema não
 * vai mais exibir a caixa de diálogo. No primeiro pedido, `false` depois da negação também
 * acontece quando o usuário fecha a caixa tocando fora; nesse caso o estado fica DENIED.
 */
internal object PermissionPolicy {

    /** API em que `POST_NOTIFICATIONS` passou a existir (Android 13, Tiramisu). */
    const val POST_NOTIFICATIONS_MIN_SDK = 33

    fun manifestName(permission: AppPermission): String = when (permission) {
        AppPermission.RECORD_AUDIO -> Manifest.permission.RECORD_AUDIO
        AppPermission.CALL_PHONE -> Manifest.permission.CALL_PHONE
        AppPermission.READ_CONTACTS -> Manifest.permission.READ_CONTACTS
        AppPermission.POST_NOTIFICATIONS -> Manifest.permission.POST_NOTIFICATIONS
    }

    /** Abaixo do Android 13 a notificação não precisa de permissão: tratada como concedida (14.1). */
    fun isApplicable(permission: AppPermission, sdkInt: Int): Boolean =
        permission != AppPermission.POST_NOTIFICATIONS || sdkInt >= POST_NOTIFICATIONS_MIN_SDK

    /**
     * Estado atual sem fazer pedido (abertura, `refresh()` em ON_START).
     *
     * @param shouldShowRationale `null` quando não há Activity para consultar.
     */
    fun currentStatus(
        applicable: Boolean,
        granted: Boolean,
        askedBefore: Boolean,
        markedPermanentlyDenied: Boolean,
        shouldShowRationale: Boolean?,
    ): PermissionStatus = when {
        !applicable || granted -> PermissionStatus.GRANTED
        // O sistema ainda aceita mostrar a caixa de diálogo: não é permanente.
        shouldShowRationale == true -> PermissionStatus.DENIED
        markedPermanentlyDenied -> PermissionStatus.PERMANENTLY_DENIED
        askedBefore -> PermissionStatus.DENIED
        else -> PermissionStatus.NOT_REQUESTED
    }

    /** Estado depois da resposta da caixa de diálogo do sistema. */
    fun statusAfterSystemResult(
        granted: Boolean,
        rationaleBeforeRequest: Boolean,
        askedBeforeRequest: Boolean,
        rationaleAfterRequest: Boolean,
    ): PermissionStatus = when {
        granted -> PermissionStatus.GRANTED
        rationaleAfterRequest -> PermissionStatus.DENIED
        rationaleBeforeRequest || askedBeforeRequest -> PermissionStatus.PERMANENTLY_DENIED
        else -> PermissionStatus.DENIED
    }
}
