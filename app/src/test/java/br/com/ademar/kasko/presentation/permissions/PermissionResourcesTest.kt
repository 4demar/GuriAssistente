package br.com.ademar.kasko.presentation.permissions

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import br.com.ademar.kasko.domain.permission.AppPermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Validates: Requirements 14.2, 14.4 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionResourcesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `explicação de cada permissão tem no máximo 200 caracteres e as duas opções`() {
        AppPermission.entries.forEach { permission ->
            val rationale = PermissionRationale.of(permission)
            val title = context.getString(rationale.titleRes)
            val message = context.getString(rationale.messageRes)
            val total = title.length + 1 + message.length
            assertTrue("$permission tem $total caracteres", total <= PermissionRationale.MAX_LENGTH)
            assertTrue(title.isNotBlank() && message.isNotBlank())
            assertEquals("Continuar", context.getString(rationale.continueRes))
            assertEquals("Agora não", context.getString(rationale.notNowRes))
        }
    }

    @Test
    fun `atalho abre os detalhes do app nas configurações`() {
        val intent = appSettingsIntent(context.packageName)

        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${context.packageName}", intent.data.toString())
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        AppPermission.entries.forEach { assertTrue(context.getString(permanentlyDeniedMessageRes(it)).isNotBlank()) }
    }
}
