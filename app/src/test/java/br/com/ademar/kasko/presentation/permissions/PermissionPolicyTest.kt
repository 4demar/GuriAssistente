package br.com.ademar.kasko.presentation.permissions

import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionStatus
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.orNull
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 14.1, 14.4, 14.9 */
class PermissionPolicyTest {

    @Test
    fun `POST_NOTIFICATIONS só se aplica a partir do Android 13`() {
        assertFalse(PermissionPolicy.isApplicable(AppPermission.POST_NOTIFICATIONS, 32))
        assertTrue(PermissionPolicy.isApplicable(AppPermission.POST_NOTIFICATIONS, 33))
        assertTrue(PermissionPolicy.isApplicable(AppPermission.RECORD_AUDIO, 26))
    }

    @Test
    fun `mapeia cada permissão para o nome do manifesto`() {
        assertEquals("android.permission.RECORD_AUDIO", PermissionPolicy.manifestName(AppPermission.RECORD_AUDIO))
        assertEquals("android.permission.CALL_PHONE", PermissionPolicy.manifestName(AppPermission.CALL_PHONE))
        assertEquals("android.permission.READ_CONTACTS", PermissionPolicy.manifestName(AppPermission.READ_CONTACTS))
        assertEquals(
            "android.permission.POST_NOTIFICATIONS",
            PermissionPolicy.manifestName(AppPermission.POST_NOTIFICATIONS),
        )
    }

    @Test
    fun `estado atual distingue nunca pedida, negada e negada permanentemente`() {
        fun status(asked: Boolean, permanent: Boolean, rationale: Boolean?) =
            PermissionPolicy.currentStatus(true, false, asked, permanent, rationale)

        assertEquals(PermissionStatus.NOT_REQUESTED, status(asked = false, permanent = false, rationale = false))
        assertEquals(PermissionStatus.NOT_REQUESTED, status(asked = false, permanent = false, rationale = null))
        assertEquals(PermissionStatus.DENIED, status(asked = true, permanent = false, rationale = false))
        assertEquals(PermissionStatus.DENIED, status(asked = true, permanent = true, rationale = true))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, status(asked = true, permanent = true, rationale = false))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, status(asked = true, permanent = true, rationale = null))
    }

    @Test
    fun `resultado do sistema marca negação permanente só quando o pedido não era o primeiro`() {
        fun after(granted: Boolean, before: Boolean, asked: Boolean, afterRationale: Boolean) =
            PermissionPolicy.statusAfterSystemResult(granted, before, asked, afterRationale)

        assertEquals(PermissionStatus.GRANTED, after(true, before = false, asked = false, afterRationale = false))
        // Primeira negação (Android 11+ passa a mostrar justificativa).
        assertEquals(PermissionStatus.DENIED, after(false, before = false, asked = false, afterRationale = true))
        // Primeiro pedido fechado tocando fora: não é permanente.
        assertEquals(PermissionStatus.DENIED, after(false, before = false, asked = false, afterRationale = false))
        // Segunda negação: o sistema não mostra mais a caixa.
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, after(false, before = true, asked = true, afterRationale = false))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, after(false, before = false, asked = true, afterRationale = false))
    }

    @Test
    fun `permissão concedida ou não aplicável é sempre GRANTED`() = runTest {
        checkAll(
            Arb.enum<AppPermission>(),
            Arb.int(26..36),
            Arb.boolean(),
            Arb.boolean(),
            Arb.boolean().orNull(),
        ) { permission, sdk, asked, permanent, rationale ->
            val applicable = PermissionPolicy.isApplicable(permission, sdk)
            val status = PermissionPolicy.currentStatus(applicable, granted = true, asked, permanent, rationale)
            assertEquals(PermissionStatus.GRANTED, status)
            if (!applicable) {
                assertEquals(
                    PermissionStatus.GRANTED,
                    PermissionPolicy.currentStatus(false, granted = false, asked, permanent, rationale),
                )
            }
        }
    }
}
