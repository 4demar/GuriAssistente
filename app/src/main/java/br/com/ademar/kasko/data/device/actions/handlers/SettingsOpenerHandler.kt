package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Intent
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import javax.inject.Inject

/**
 * Abre o painel de Wi-Fi (8.15), as configurações de Bluetooth (8.16) e as 7 telas de
 * configurações do sistema (8.1), tentando os fallbacks de [SettingsIntentPlan] em ordem.
 *
 * Trata [DeviceAction.OpenWifiPanel], [DeviceAction.OpenBluetoothSettings] e
 * [DeviceAction.OpenSystemSettings]; qualquer outra ação devolve falha UNSUPPORTED_FUNCTION.
 */
class SettingsOpenerHandler @Inject constructor(
    private val launcher: ActivityLauncher,
) : DeviceActionHandler<DeviceAction> {

    override suspend fun handle(action: DeviceAction): DeviceActionResult {
        val actions = SettingsIntentPlan.actionsFor(action)
            ?: return ResultDescriptions.failureResult(FailureReason.UNSUPPORTED_FUNCTION, action.toolName)
        val index = launcher.startFirst(actions.map { Intent(it) })
            ?: return ResultDescriptions.failureResult(
                FailureReason.UNKNOWN,
                "a tela de configurações pedida não está disponível neste celular.",
            )
        return ResultDescriptions.successResult(SettingsIntentPlan.successDescription(action, actions[index]))
    }
}
