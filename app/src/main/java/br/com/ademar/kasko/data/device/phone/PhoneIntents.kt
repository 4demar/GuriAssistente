package br.com.ademar.kasko.data.device.phone

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import br.com.ademar.kasko.data.device.actions.handlers.ActivityLauncher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Operações Android usadas pelos handlers de ligação e WhatsApp. Separadas atrás desta
 * interface para que a lógica dos handlers rode em testes na JVM.
 * Todas devolvem false/null em vez de lançar.
 */
interface PhoneIntents {
    /** `ACTION_CALL tel:<number>`; false se não iniciou (ex.: `SecurityException` sem `CALL_PHONE`). */
    fun startCall(number: String): Boolean

    /** `ACTION_DIAL tel:<number>`: abre o discador com o número, sem ligar. */
    fun openDialer(number: String): Boolean

    /** Primeiro pacote de [WhatsAppLink.PACKAGES] instalado e habilitado, ou null. */
    fun installedWhatsAppPackage(): String?

    /** `ACTION_VIEW <url>` restrito a [packageName]; nunca cai no navegador. */
    fun openWhatsApp(packageName: String, url: String): Boolean
}

/** Pacotes e link do WhatsApp (8.11, 8.12), em Kotlin puro. */
object WhatsAppLink {
    /** WhatsApp primeiro, depois WhatsApp Business; ambos declarados em `<queries>` no manifesto. */
    val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    fun url(internationalDigits: String): String = "https://wa.me/$internationalDigits"

    fun firstInstalled(isInstalled: (String) -> Boolean): String? = PACKAGES.firstOrNull(isInstalled)
}

class AndroidPhoneIntents @Inject constructor(
    @ApplicationContext private val context: Context,
    private val launcher: ActivityLauncher,
) : PhoneIntents {

    override fun startCall(number: String): Boolean =
        launcher.start(Intent(Intent.ACTION_CALL, telUri(number)))

    override fun openDialer(number: String): Boolean =
        launcher.start(Intent(Intent.ACTION_DIAL, telUri(number)))

    override fun installedWhatsAppPackage(): String? = WhatsAppLink.firstInstalled(::isInstalledAndEnabled)

    override fun openWhatsApp(packageName: String, url: String): Boolean =
        launcher.start(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(packageName))

    /** `fromParts` codifica `#` e outros caracteres reservados do número. */
    private fun telUri(number: String): Uri = Uri.fromParts("tel", number, null)

    private fun isInstalledAndEnabled(packageName: String): Boolean = try {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
        info.enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}
