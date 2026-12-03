package br.com.ademar.kasko.data.device.actions

import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions
import br.com.ademar.kasko.data.device.actions.handlers.AlarmHandler
import br.com.ademar.kasko.data.device.actions.handlers.AppLauncherHandler
import br.com.ademar.kasko.data.device.actions.handlers.BatteryHandler
import br.com.ademar.kasko.data.device.actions.handlers.CallHandler
import br.com.ademar.kasko.data.device.actions.handlers.DateTimeHandler
import br.com.ademar.kasko.data.device.actions.handlers.DeviceActionHandler
import br.com.ademar.kasko.data.device.actions.handlers.NetworkHandler
import br.com.ademar.kasko.data.device.actions.handlers.SettingsOpenerHandler
import br.com.ademar.kasko.data.device.actions.handlers.TimerHandler
import br.com.ademar.kasko.data.device.actions.handlers.TorchHandler
import br.com.ademar.kasko.data.device.actions.handlers.WhatsAppHandler
import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.logic.ValidationResult
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.ToolDefinition
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.DeviceActionExecutor
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/** Um handler por tipo de [DeviceAction]; Wi-Fi, Bluetooth e configurações compartilham [settings]. */
internal class DeviceActionHandlers(
    val openApp: DeviceActionHandler<DeviceAction.OpenApp>,
    val battery: DeviceActionHandler<DeviceAction.GetBatteryStatus>,
    val network: DeviceActionHandler<DeviceAction.GetNetworkStatus>,
    val dateTime: DeviceActionHandler<DeviceAction.GetCurrentDateTime>,
    val alarm: DeviceActionHandler<DeviceAction.SetAlarm>,
    val timer: DeviceActionHandler<DeviceAction.SetTimer>,
    val call: DeviceActionHandler<DeviceAction.MakeCall>,
    val whatsApp: DeviceActionHandler<DeviceAction.OpenWhatsAppChat>,
    val torch: DeviceActionHandler<DeviceAction.SetFlashlight>,
    val settings: DeviceActionHandler<DeviceAction>,
)

/**
 * [DeviceActionExecutor] do Android (Requisitos 8.1, 8.17, 8.18).
 *
 * Valida a ação com [DeviceActionValidator] antes do despacho (ação inválida não chega a
 * nenhum handler) e despacha pelo tipo. [ActionOrigin] não participa do despacho, então o
 * resultado é o mesmo para `CLOUD` e `OFFLINE_PARSER`. Exceções inesperadas viram falha
 * `UNKNOWN` (sem expor a mensagem da exceção); cancelamento é repropagado. A descrição do
 * resultado é sempre não vazia e com no máximo 500 caracteres.
 */
@Singleton
class AndroidDeviceActionExecutor internal constructor(
    private val handlers: DeviceActionHandlers,
) : DeviceActionExecutor {

    @Inject
    constructor(
        appLauncher: AppLauncherHandler,
        battery: BatteryHandler,
        network: NetworkHandler,
        dateTime: DateTimeHandler,
        alarm: AlarmHandler,
        timer: TimerHandler,
        call: CallHandler,
        whatsApp: WhatsAppHandler,
        torch: TorchHandler,
        settings: SettingsOpenerHandler,
    ) : this(
        DeviceActionHandlers(
            openApp = appLauncher,
            battery = battery,
            network = network,
            dateTime = dateTime,
            alarm = alarm,
            timer = timer,
            call = call,
            whatsApp = whatsApp,
            torch = torch,
            settings = settings,
        ),
    )

    override val supportedTools: List<ToolDefinition> = ToolDefinitions.all

    @Suppress("UNUSED_PARAMETER") // A origem não altera o resultado (8.18).
    override suspend fun execute(action: DeviceAction, origin: ActionOrigin): DeviceActionResult {
        val validation = DeviceActionValidator.validate(action)
        if (validation is ValidationResult.Invalid) return ResultDescriptions.invalidResult(validation)

        val result = try {
            dispatch(action)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ResultDescriptions.failureResult(FailureReason.UNKNOWN)
        }
        return normalize(result)
    }

    private suspend fun dispatch(action: DeviceAction): DeviceActionResult = when (action) {
        is DeviceAction.OpenApp -> handlers.openApp.handle(action)
        DeviceAction.GetBatteryStatus -> handlers.battery.handle(DeviceAction.GetBatteryStatus)
        DeviceAction.GetNetworkStatus -> handlers.network.handle(DeviceAction.GetNetworkStatus)
        DeviceAction.GetCurrentDateTime -> handlers.dateTime.handle(DeviceAction.GetCurrentDateTime)
        is DeviceAction.SetAlarm -> handlers.alarm.handle(action)
        is DeviceAction.SetTimer -> handlers.timer.handle(action)
        is DeviceAction.MakeCall -> handlers.call.handle(action)
        is DeviceAction.OpenWhatsAppChat -> handlers.whatsApp.handle(action)
        is DeviceAction.SetFlashlight -> handlers.torch.handle(action)
        DeviceAction.OpenWifiPanel,
        DeviceAction.OpenBluetoothSettings,
        is DeviceAction.OpenSystemSettings,
        -> handlers.settings.handle(action)
    }

    /** Garante descrição não vazia e com até 500 caracteres, mesmo se o handler falhar nisso. */
    private fun normalize(result: DeviceActionResult): DeviceActionResult = when (result) {
        is DeviceActionResult.Success -> result.copy(description = ResultDescriptions.sanitize(result.description))
        is DeviceActionResult.Failure -> result.copy(
            description = ResultDescriptions.sanitize(result.description, ResultDescriptions.DEFAULT_FAILURE_TEXT),
        )
        is DeviceActionResult.Candidates -> result.copy(
            description = ResultDescriptions.sanitize(result.description, ResultDescriptions.candidates("", emptyList())),
        )
    }
}
