package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.repository.ConnectivityMonitor
import javax.inject.Inject

/** 8.6: tipo de conexão ativa e internet validada, lidos de [ConnectivityMonitor.currentStatus]. */
class NetworkHandler @Inject constructor(
    private val connectivityMonitor: ConnectivityMonitor,
) : DeviceActionHandler<DeviceAction.GetNetworkStatus> {

    override suspend fun handle(action: DeviceAction.GetNetworkStatus): DeviceActionResult {
        val data = NetworkDataMapper.map(connectivityMonitor.currentStatus())
        return ResultDescriptions.successResult(ResultDescriptions.network(data), data)
    }
}

object NetworkDataMapper {
    /** `validated` é sempre false quando o tipo é NONE (8.6). */
    fun map(status: NetworkStatus): ActionData.Network =
        ActionData.Network(status.type, status.validated && status.type != NetworkType.NONE)
}
