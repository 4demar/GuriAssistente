package br.com.ademar.kasko.presentation.permissions

import android.content.Context
import br.com.ademar.kasko.domain.permission.AppPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Memória de pedidos já feitos, necessária para distinguir "nunca pedida" de "negada
 * permanentemente" (o Android responde `shouldShowRequestPermissionRationale == false` nos dois).
 */
interface PermissionFlagStore {
    fun wasAsked(permission: AppPermission): Boolean
    fun markAsked(permission: AppPermission)
    fun isPermanentlyDenied(permission: AppPermission): Boolean
    fun setPermanentlyDenied(permission: AppPermission, value: Boolean)
}

/**
 * Guarda as marcas em `SharedPreferences` (`kasko_permissions.xml`). Foi escolhido em vez do
 * DataStore porque `refresh()` é síncrono e as leituras são poucas e pequenas; a gravação usa
 * `apply()` (assíncrona). O arquivo fica fora do backup e da transferência entre dispositivos,
 * como as próprias concessões de permissão do sistema.
 */
@Singleton
class SharedPreferencesPermissionFlagStore @Inject constructor(
    @ApplicationContext context: Context,
) : PermissionFlagStore {

    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun wasAsked(permission: AppPermission): Boolean = prefs.getBoolean(askedKey(permission), false)

    override fun markAsked(permission: AppPermission) {
        prefs.edit().putBoolean(askedKey(permission), true).apply()
    }

    override fun isPermanentlyDenied(permission: AppPermission): Boolean =
        prefs.getBoolean(permanentKey(permission), false)

    override fun setPermanentlyDenied(permission: AppPermission, value: Boolean) {
        if (isPermanentlyDenied(permission) == value) return
        prefs.edit().putBoolean(permanentKey(permission), value).apply()
    }

    private fun askedKey(permission: AppPermission) = "asked_${permission.name}"
    private fun permanentKey(permission: AppPermission) = "permanently_denied_${permission.name}"

    companion object {
        const val FILE_NAME = "kasko_permissions"
    }
}
