package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.ToolDefinition

interface DeviceActionExecutor {
    suspend fun execute(action: DeviceAction, origin: ActionOrigin): DeviceActionResult

    /** Uma Tool_Definition por Device_Action (5.3). */
    val supportedTools: List<ToolDefinition>
}

/** Origem do pedido; não altera o resultado da execução (8.18). */
enum class ActionOrigin { CLOUD, OFFLINE_PARSER }
