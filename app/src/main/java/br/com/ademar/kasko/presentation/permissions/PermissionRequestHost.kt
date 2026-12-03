package br.com.ademar.kasko.presentation.permissions

import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Parte do pedido que precisa de uma Activity: abrir a caixa de diálogo do sistema e consultar
 * `shouldShowRequestPermissionRationale`. O resultado volta por
 * [AndroidPermissionManager.onSystemResult], não pelo host, para sobreviver à recriação da
 * Activity (a Activity Result API entrega o resultado ao launcher registrado na nova instância).
 */
interface PermissionRequestHost {
    /** Abre a caixa de diálogo do sistema para uma única permissão. Chamar na thread principal. */
    fun launch(manifestPermission: String)

    fun shouldShowRationale(manifestPermission: String): Boolean
}

/**
 * Host baseado na Activity Result API (`RequestPermission`, uma permissão por pedido).
 *
 * Deve ser criado em `onCreate`, antes de STARTED, como exige `registerForActivityResult`:
 * `ActivityPermissionRequestHost.attach(this, permissionManager)`. Ele se desliga do manager
 * sozinho em `onDestroy`.
 */
class ActivityPermissionRequestHost private constructor(
    private val activity: ComponentActivity,
    private val manager: AndroidPermissionManager,
) : PermissionRequestHost, DefaultLifecycleObserver {

    private val launcher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            manager.onSystemResult(granted)
        }

    override fun launch(manifestPermission: String) = launcher.launch(manifestPermission)

    override fun shouldShowRationale(manifestPermission: String): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(activity, manifestPermission)

    override fun onDestroy(owner: LifecycleOwner) {
        activity.lifecycle.removeObserver(this)
        manager.detachHost(this, finishing = !activity.isChangingConfigurations)
    }

    companion object {
        fun attach(activity: ComponentActivity, manager: AndroidPermissionManager): ActivityPermissionRequestHost =
            ActivityPermissionRequestHost(activity, manager).also { host ->
                activity.lifecycle.addObserver(host)
                manager.attachHost(host)
            }
    }
}
