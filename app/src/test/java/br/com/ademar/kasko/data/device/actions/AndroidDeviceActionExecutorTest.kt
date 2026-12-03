package br.com.ademar.kasko.data.device.actions

import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions
import br.com.ademar.kasko.data.device.actions.handlers.DeviceActionHandler
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.repository.ActionOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Validates: Requirements 8.1, 8.17, 8.18 */
class AndroidDeviceActionExecutorTest {

    /** Registra as ações recebidas por nome de handler e devolve sucesso com o nome do handler. */
    private class Recorder {
        val calls = mutableListOf<Pair<String, DeviceAction>>()
        var failWith: Exception? = null
        var resultOverride: DeviceActionResult? = null

        fun <A : DeviceAction> handler(name: String) = DeviceActionHandler<A> { action ->
            calls += name to action
            failWith?.let { throw it }
            resultOverride ?: DeviceActionResult.Success("handled by $name")
        }
    }

    private fun executor(recorder: Recorder) = AndroidDeviceActionExecutor(
        DeviceActionHandlers(
            openApp = recorder.handler("openApp"),
            battery = recorder.handler("battery"),
            network = recorder.handler("network"),
            dateTime = recorder.handler("dateTime"),
            alarm = recorder.handler("alarm"),
            timer = recorder.handler("timer"),
            call = recorder.handler("call"),
            whatsApp = recorder.handler("whatsApp"),
            torch = recorder.handler("torch"),
            settings = recorder.handler("settings"),
        ),
    )

    private val routes: List<Pair<DeviceAction, String>> = listOf(
        DeviceAction.OpenApp("Spotify") to "openApp",
        DeviceAction.GetBatteryStatus to "battery",
        DeviceAction.GetNetworkStatus to "network",
        DeviceAction.GetCurrentDateTime to "dateTime",
        DeviceAction.SetAlarm(7, 30, "Acordar") to "alarm",
        DeviceAction.SetTimer(300) to "timer",
        DeviceAction.MakeCall(contactName = "Maria") to "call",
        DeviceAction.OpenWhatsAppChat(phoneNumber = "51999990000") to "whatsApp",
        DeviceAction.SetFlashlight(true) to "torch",
        DeviceAction.OpenWifiPanel to "settings",
        DeviceAction.OpenBluetoothSettings to "settings",
        DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY) to "settings",
    )

    @Test
    fun `cada tipo de acao vai para o seu handler`() = runTest {
        val recorder = Recorder()
        val executor = executor(recorder)

        for ((action, expected) in routes) {
            recorder.calls.clear()
            val result = executor.execute(action, ActionOrigin.CLOUD)

            assertEquals(listOf(expected to action), recorder.calls, "rota de ${action.toolName}")
            assertEquals(DeviceActionResult.Success("handled by $expected"), result)
        }
    }

    @Test
    fun `acao invalida nao chega a nenhum handler`() = runTest {
        val recorder = Recorder()
        val executor = executor(recorder)
        val invalid = listOf(
            DeviceAction.OpenApp("  ") to FailureReason.MISSING_PARAMETER,
            DeviceAction.SetAlarm(24, 0) to FailureReason.INVALID_PARAMETER,
            DeviceAction.SetAlarm(7, 60) to FailureReason.INVALID_PARAMETER,
            DeviceAction.SetTimer(0) to FailureReason.INVALID_PARAMETER,
            DeviceAction.SetTimer(86_401) to FailureReason.INVALID_PARAMETER,
            DeviceAction.SetTimer(60, "x".repeat(101)) to FailureReason.INVALID_PARAMETER,
            DeviceAction.MakeCall() to FailureReason.MISSING_PARAMETER,
            DeviceAction.OpenWhatsAppChat(contactName = " ", phoneNumber = "") to FailureReason.MISSING_PARAMETER,
        )

        for ((action, reason) in invalid) {
            val result = executor.execute(action, ActionOrigin.OFFLINE_PARSER)
            assertTrue(result is DeviceActionResult.Failure, "${action.toolName} deveria falhar")
            assertEquals(reason, (result as DeviceActionResult.Failure).reason)
            assertTrue(result.description.isNotBlank())
        }
        assertTrue(recorder.calls.isEmpty(), "nenhum handler deveria ser chamado: ${recorder.calls}")
    }

    @Test
    fun `excecao inesperada vira falha UNKNOWN sem expor a mensagem`() = runTest {
        val recorder = Recorder().apply { failWith = IllegalStateException("segredo interno") }

        val result = executor(recorder).execute(DeviceAction.SetFlashlight(false), ActionOrigin.CLOUD)

        assertTrue(result is DeviceActionResult.Failure)
        assertEquals(FailureReason.UNKNOWN, (result as DeviceActionResult.Failure).reason)
        assertFalse(result.description.contains("segredo"))
        assertTrue(result.description.isNotBlank())
    }

    @Test
    fun `cancelamento e repropagado`() = runTest {
        val recorder = Recorder().apply { failWith = CancellationException("cancelado") }

        assertThrows<CancellationException> {
            executor(recorder).execute(DeviceAction.GetBatteryStatus, ActionOrigin.CLOUD)
        }
    }

    @Test
    fun `mesmo resultado para CLOUD e OFFLINE_PARSER`() = runTest {
        val recorder = Recorder()
        val executor = executor(recorder)
        val all = routes.map { it.first } + DeviceAction.SetAlarm(25, 0) + DeviceAction.MakeCall()

        for (action in all) {
            assertEquals(
                executor.execute(action, ActionOrigin.CLOUD),
                executor.execute(action, ActionOrigin.OFFLINE_PARSER),
                action.toolName,
            )
        }
    }

    @Test
    fun `descricao do handler e normalizada para nao vazia e ate 500 caracteres`() = runTest {
        val recorder = Recorder()
        val executor = executor(recorder)

        recorder.resultOverride = DeviceActionResult.Success("a".repeat(600))
        val long = executor.execute(DeviceAction.GetBatteryStatus, ActionOrigin.CLOUD)
        assertEquals(ResultDescriptions.MAX_LENGTH, long.description.length)

        recorder.resultOverride = DeviceActionResult.Failure("   ", FailureReason.NO_FLASH)
        val blank = executor.execute(DeviceAction.SetFlashlight(true), ActionOrigin.CLOUD)
        assertEquals(DeviceActionResult.Failure(ResultDescriptions.DEFAULT_FAILURE_TEXT, FailureReason.NO_FLASH), blank)
    }

    @Test
    fun `supportedTools sao as ToolDefinitions`() {
        assertEquals(ToolDefinitions.all, executor(Recorder()).supportedTools)
    }
}
