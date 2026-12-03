package br.com.ademar.kasko.domain.permission

import kotlinx.coroutines.flow.StateFlow

/** Permissões em tempo de execução (Requisito 14). Implementação em presentation/permissions. */
interface PermissionManager {
    val permissions: StateFlow<Map<AppPermission, PermissionStatus>>

    /** Exibe a justificativa antes do pedido do sistema (14.2). */
    suspend fun request(permission: AppPermission): PermissionStatus

    /** Reavalia os estados em ON_START (14.9). */
    fun refresh()
}

enum class AppPermission { RECORD_AUDIO, CALL_PHONE, READ_CONTACTS, POST_NOTIFICATIONS }

enum class PermissionStatus { GRANTED, DENIED, PERMANENTLY_DENIED, NOT_REQUESTED }
