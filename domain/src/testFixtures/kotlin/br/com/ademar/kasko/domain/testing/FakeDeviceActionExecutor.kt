package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.logic.ValidationResult
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.ToolDefinition
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.DeviceActionExecutor

/** Uma execução registrada pelo [FakeDeviceActionExecutor]. */
data class ActionExecution(val action: DeviceAction, val origin: ActionOrigin)

/**
 * Executor simulado que registra cada execução.
 *
 * O resultado vem de [handler], que por padrão valida com [DeviceActionValidator] e descreve com
 * [ResultDescriptions] (sucesso ou falha de parâmetro). A origem nunca muda o resultado (8.18).
 */
class FakeDeviceActionExecutor(
    override val supportedTools: List<ToolDefinition> = TestToolDefinitions.all,
    @Volatile var handler: suspend (DeviceAction) -> DeviceActionResult = ::defaultResult,
) : DeviceActionExecutor {

    private val lock = Any()
    private val _executions = mutableListOf<ActionExecution>()

    val executions: List<ActionExecution> get() = synchronized(lock) { _executions.toList() }
    val executeCallCount: Int get() = synchronized(lock) { _executions.size }
    val executedActions: List<DeviceAction> get() = executions.map { it.action }

    override suspend fun execute(action: DeviceAction, origin: ActionOrigin): DeviceActionResult {
        synchronized(lock) { _executions += ActionExecution(action, origin) }
        return handler(action)
    }

    fun reset() = synchronized(lock) { _executions.clear() }

    companion object {
        fun defaultResult(action: DeviceAction): DeviceActionResult =
            when (val v = DeviceActionValidator.validate(action)) {
                is ValidationResult.Invalid -> ResultDescriptions.invalidResult(v)
                ValidationResult.Valid -> ResultDescriptions.successResult(ResultDescriptions.success(action))
            }
    }
}
