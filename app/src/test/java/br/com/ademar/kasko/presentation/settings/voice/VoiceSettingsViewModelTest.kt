package br.com.ademar.kasko.presentation.settings.voice

import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.permission.PermissionStatus
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SetBackgroundListeningUseCase
import br.com.ademar.kasko.domain.usecase.SetWakeWordEnabledUseCase
import br.com.ademar.kasko.voice.service.WakeWordServiceController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettingsRepository()
    private val permissions = FakePermissionManager()
    private val controller = RecordingController()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = VoiceSettingsViewModel(
        ObserveSettingsUseCase(settings),
        SetWakeWordEnabledUseCase(settings),
        SetBackgroundListeningUseCase(settings),
        permissions,
        controller,
    )

    @Test
    fun `microfone negado mantem a palavra de ativacao desligada e mostra mensagem`() = runTest(dispatcher) {
        permissions.statuses[AppPermission.RECORD_AUDIO] = PermissionStatus.DENIED
        val vm = viewModel()
        advanceUntilIdle()

        vm.onWakeWordToggled(true)
        advanceUntilIdle()

        assertFalse(vm.state.value.wakeWordEnabled)
        assertFalse(settings.current.wakeWordEnabled)
        assertTrue(settings.writes.isEmpty())
        assertEquals(VoiceSettingsMessage.MICROPHONE_REQUIRED, vm.state.value.message)
        assertNull(vm.state.value.permanentlyDeniedPermission)
        assertFalse(vm.state.value.busy)

        vm.onMessageShown()
        assertNull(vm.state.value.message)
    }

    @Test
    fun `microfone concedido liga a palavra de ativacao sem iniciar o servico`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.onWakeWordToggled(true)
        advanceUntilIdle()

        assertTrue(vm.state.value.wakeWordEnabled)
        assertTrue(settings.current.wakeWordEnabled)
        assertEquals(listOf(AppPermission.RECORD_AUDIO), permissions.requested)
        assertTrue(controller.calls.isEmpty())
    }

    @Test
    fun `escuta em segundo plano pede microfone e notificacao, grava e inicia o servico`() = runTest(dispatcher) {
        settings.set(SettingsSnapshot(wakeWordEnabled = true))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onBackgroundListeningToggled(true)
        advanceUntilIdle()

        assertEquals(listOf(AppPermission.RECORD_AUDIO, AppPermission.POST_NOTIFICATIONS), permissions.requested)
        assertTrue(vm.state.value.backgroundListeningEnabled)
        assertTrue(settings.current.backgroundListeningEnabled)
        assertEquals(listOf("start"), controller.calls)
    }

    @Test
    fun `notificacao negada de vez mantem a escuta desligada e expoe o atalho`() = runTest(dispatcher) {
        settings.set(SettingsSnapshot(wakeWordEnabled = true))
        permissions.statuses[AppPermission.POST_NOTIFICATIONS] = PermissionStatus.PERMANENTLY_DENIED
        val vm = viewModel()
        advanceUntilIdle()

        vm.onBackgroundListeningToggled(true)
        advanceUntilIdle()

        assertFalse(settings.current.backgroundListeningEnabled)
        assertTrue(controller.calls.isEmpty())
        assertEquals(VoiceSettingsMessage.NOTIFICATIONS_REQUIRED, vm.state.value.message)
        assertEquals(AppPermission.POST_NOTIFICATIONS, vm.state.value.permanentlyDeniedPermission)

        vm.onPermanentlyDeniedShown()
        assertNull(vm.state.value.permanentlyDeniedPermission)
    }

    @Test
    fun `desligar a palavra de ativacao tambem desliga a escuta e para o servico`() = runTest(dispatcher) {
        settings.set(SettingsSnapshot(wakeWordEnabled = true, backgroundListeningEnabled = true))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onWakeWordToggled(false)
        advanceUntilIdle()

        assertFalse(settings.current.wakeWordEnabled)
        assertFalse(settings.current.backgroundListeningEnabled)
        assertFalse(vm.state.value.wakeWordEnabled)
        assertFalse(vm.state.value.backgroundListeningEnabled)
        assertEquals(listOf("stop"), controller.calls)
        assertTrue(permissions.requested.isEmpty())
    }

    @Test
    fun `alternancias durante pedido de permissao sao ignoradas`() = runTest(dispatcher) {
        val pending = CompletableDeferred<PermissionStatus>()
        permissions.pending = pending
        val vm = viewModel()
        advanceUntilIdle()

        vm.onWakeWordToggled(true)
        advanceUntilIdle()
        assertTrue(vm.state.value.busy)

        vm.onBackgroundListeningToggled(true)
        vm.onWakeWordToggled(true)
        advanceUntilIdle()
        assertEquals(listOf(AppPermission.RECORD_AUDIO), permissions.requested)

        pending.complete(PermissionStatus.GRANTED)
        advanceUntilIdle()

        assertFalse(vm.state.value.busy)
        assertTrue(settings.current.wakeWordEnabled)
        assertFalse(settings.current.backgroundListeningEnabled)
        assertTrue(controller.calls.isEmpty())
    }

    /** Estados programáveis; o padrão é GRANTED. [pending] segura o próximo pedido. */
    private class FakePermissionManager : PermissionManager {
        val statuses = mutableMapOf<AppPermission, PermissionStatus>()
        val requested = mutableListOf<AppPermission>()
        var pending: CompletableDeferred<PermissionStatus>? = null

        override val permissions: StateFlow<Map<AppPermission, PermissionStatus>> = MutableStateFlow(emptyMap())

        override suspend fun request(permission: AppPermission): PermissionStatus {
            requested += permission
            pending?.let {
                pending = null
                return it.await()
            }
            return statuses[permission] ?: PermissionStatus.GRANTED
        }

        override fun refresh() = Unit
    }

    private class RecordingController : WakeWordServiceController {
        val calls = mutableListOf<String>()
        override fun start() {
            calls += "start"
        }

        override fun stop() {
            calls += "stop"
        }
    }
}
