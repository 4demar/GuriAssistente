package br.com.ademar.guri.data.device.actions.handlers

import br.com.ademar.guri.domain.logic.ResultDescriptions
import br.com.ademar.guri.domain.model.ActionData
import br.com.ademar.guri.domain.model.DeviceAction
import br.com.ademar.guri.domain.model.DeviceActionResult
import br.com.ademar.guri.domain.model.NetworkStatus
import br.com.ademar.guri.domain.model.NetworkType
import br.com.ademar.guri.domain.repository.ConnectivityMonitor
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
