package br.com.ademar.kasko.presentation.permissions

import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 14.1, 14.2, 14.4, 14.9, 2.9, 3.7 */
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidPermissionManagerTest {

    private val granted = mutableSetOf<String>()
    private val checker = PermissionChecker { it in granted }
    private val flags = InMemoryFlags()
    private val host = FakeHost()

    private val mic = AppPermission.RECORD_AUDIO
    private val micManifest = "android.permission.RECORD_AUDIO"

    private fun manager(sdkInt: Int = 34, attach: Boolean = true) =
        AndroidPermissionManager(checker, flags, sdkInt).also { if (attach) it.attachHost(host) }

    @Test
    fun `na abertura nada é pedido e POST_NOTIFICATIONS abaixo do Android 13 conta como concedida`() {
        val manager = manager(sdkInt = 32)

        assertTrue(host.launched.isEmpty())
        assertNull(manager.rationale.value)
        assertEquals(PermissionStatus.NOT_REQUESTED, manager.permissions.value[mic])
        assertEquals(PermissionStatus.GRANTED, manager.permissions.value[AppPermission.POST_NOTIFICATIONS])
        assertEquals(PermissionStatus.NOT_REQUESTED, manager(sdkInt = 33).permissions.value[AppPermission.POST_NOTIFICATIONS])
    }

    @Test
    fun `permissão já concedida volta GRANTED sem explicação nem caixa do sistema`() = runTest {
        granted += micManifest
        val manager = manager()

        assertEquals(PermissionStatus.GRANTED, manager.request(mic))
        assertTrue(host.launched.isEmpty())
    }

    @Test
    fun `agora não encerra sem caixa do sistema`() = runTest {
        val manager = manager()
        val result = async { manager.request(mic) }
        runCurrent()

        assertEquals(mic, manager.rationale.value?.permission)
        manager.onRationaleNotNow()

        assertEquals(PermissionStatus.NOT_REQUESTED, result.await())
        assertTrue(host.launched.isEmpty())
        assertNull(manager.rationale.value)
    }

    @Test
    fun `continuar abre a caixa do sistema só para a permissão pedida`() = runTest {
        val manager = manager()
        val result = async { manager.request(mic) }
        runCurrent()
        manager.onRationaleContinue()
        runCurrent()

        assertEquals(listOf(micManifest), host.launched)
        assertNull(manager.rationale.value)
        granted += micManifest
        manager.onSystemResult(true)

        assertEquals(PermissionStatus.GRANTED, result.await())
        assertEquals(PermissionStatus.GRANTED, manager.permissions.value[mic])
    }

    @Test
    fun `segunda negação vira permanente e o próximo pedido não abre nada`() = runTest {
        val manager = manager()

        // Primeira negação: o sistema passa a mostrar justificativa.
        assertEquals(PermissionStatus.DENIED, deny(manager, rationaleAfter = true))

        // Segunda negação com "não perguntar de novo".
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, deny(manager, rationaleAfter = false))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, manager.permissions.value[mic])

        host.launched.clear()
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, manager.request(mic))
        assertTrue(host.launched.isEmpty())
        assertNull(manager.rationale.value)
    }

    @Test
    fun `refresh reflete concessão e revogação feitas nas configurações`() = runTest {
        val manager = manager()
        deny(manager, rationaleAfter = true)
        deny(manager, rationaleAfter = false)

        granted += micManifest
        manager.refresh()
        assertEquals(PermissionStatus.GRANTED, manager.permissions.value[mic])

        // Revogada nas configurações: a marca permanente foi limpa e o app pode pedir de novo.
        granted -= micManifest
        host.rationale = false
        manager.refresh()
        assertEquals(PermissionStatus.DENIED, manager.permissions.value[mic])
    }

    @Test
    fun `Activity encerrada durante a explicação termina o pedido sem caixa do sistema`() = runTest {
        val manager = manager()
        val result = async { manager.request(mic) }
        runCurrent()

        manager.detachHost(host, finishing = true)

        assertEquals(PermissionStatus.NOT_REQUESTED, result.await())
        assertTrue(host.launched.isEmpty())
    }

    @Test
    fun `sem Activity ligada continuar não abre nada`() = runTest {
        val manager = manager(attach = false)
        val result = async { manager.request(mic) }
        runCurrent()
        manager.onRationaleContinue()

        assertEquals(PermissionStatus.NOT_REQUESTED, result.await())
        assertTrue(host.launched.isEmpty())
    }

    private suspend fun TestScope.deny(
        manager: AndroidPermissionManager,
        rationaleAfter: Boolean,
    ): PermissionStatus {
        val result = async { manager.request(mic) }
        runCurrent()
        manager.onRationaleContinue()
        runCurrent()
        host.rationale = rationaleAfter
        manager.onSystemResult(false)
        return result.await()
    }

    private class FakeHost : PermissionRequestHost {
        val launched = mutableListOf<String>()
        var rationale = false
        override fun launch(manifestPermission: String) {
            launched += manifestPermission
        }
        override fun shouldShowRationale(manifestPermission: String): Boolean = rationale
    }

    private class InMemoryFlags : PermissionFlagStore {
        private val asked = mutableSetOf<AppPermission>()
        private val permanent = mutableSetOf<AppPermission>()
        override fun wasAsked(permission: AppPermission) = permission in asked
        override fun markAsked(permission: AppPermission) {
            asked += permission
        }
        override fun isPermanentlyDenied(permission: AppPermission) = permission in permanent
        override fun setPermanentlyDenied(permission: AppPermission, value: Boolean) {
            if (value) permanent += permission else permanent -= permission
        }
    }
}
