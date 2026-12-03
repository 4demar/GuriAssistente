package br.com.ademar.kasko.data.device

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Consulta, sem pedir, se uma permissão de runtime está concedida agora.
 *
 * Os handlers de ação consultam no momento da execução (o usuário pode revogar nas
 * configurações a qualquer hora). Pedir a permissão é papel do `PermissionManager` (tarefa 16.3).
 */
fun interface PermissionChecker {
    fun isGranted(permission: String): Boolean
}

class AndroidPermissionChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) : PermissionChecker {
    override fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
