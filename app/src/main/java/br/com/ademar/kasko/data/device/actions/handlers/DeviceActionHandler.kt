package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult

/**
 * Executa um tipo de [DeviceAction] no Android e devolve um [DeviceActionResult] estruturado
 * (8.17). O `AndroidDeviceActionExecutor` valida a ação antes e despacha para o handler
 * correspondente; o handler não lança exceções para o chamador, toda falha vira
 * [DeviceActionResult.Failure].
 */
fun interface DeviceActionHandler<in A : DeviceAction> {
    suspend fun handle(action: A): DeviceActionResult
}
