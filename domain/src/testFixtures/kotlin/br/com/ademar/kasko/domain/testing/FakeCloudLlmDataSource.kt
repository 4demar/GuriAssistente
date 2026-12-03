package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** Um passo programado da nuvem simulada: resultado devolvido após [delayMillis] (tempo virtual). */
data class CloudStep(val result: CloudResult, val delayMillis: Long = 0)

/**
 * Nuvem simulada com sequência programável de resultados e atrasos.
 *
 * Cada `generate` consome o próximo [CloudStep] da fila; com a fila vazia devolve [defaultResult]
 * sem atraso. O atraso usa `kotlinx.coroutines.delay`, então funciona com tempo virtual
 * (`runTest`/`advanceTimeBy`) e pode ser cancelado pelo `withTimeout` do repositório.
 */
class FakeCloudLlmDataSource(
    var defaultResult: CloudResult = CloudResult.Success(DEFAULT_TEXT),
    var connectionTestResult: ConnectionTestResult = ConnectionTestResult.SUCCESS,
) : CloudLlmDataSource {

    private val lock = Any()
    private val steps = ArrayDeque<CloudStep>()
    private val _requests = mutableListOf<CloudRequest>()
    private val _testedKeys = mutableListOf<String>()
    private var _completed = 0
    private var _cancelled = 0

    /** Pedidos recebidos por `generate`, em ordem. */
    val requests: List<CloudRequest> get() = synchronized(lock) { _requests.toList() }

    /** Número de chamadas a `generate` (inclui as canceladas). */
    val generateCallCount: Int get() = synchronized(lock) { _requests.size }

    /** Chamadas a `generate` que devolveram resultado. */
    val completedCount: Int get() = synchronized(lock) { _completed }

    /** Chamadas a `generate` canceladas durante o atraso (ex.: Cloud_Timeout). */
    val cancelledCount: Int get() = synchronized(lock) { _cancelled }

    /** Chaves recebidas por `testConnection`, em ordem. */
    val testedKeys: List<String> get() = synchronized(lock) { _testedKeys.toList() }

    /** Passos ainda não consumidos. */
    val remainingSteps: Int get() = synchronized(lock) { steps.size }

    fun enqueue(result: CloudResult, delayMillis: Long = 0) = enqueue(CloudStep(result, delayMillis))

    fun enqueue(step: CloudStep) {
        require(step.delayMillis >= 0) { "delayMillis deve ser >= 0" }
        synchronized(lock) { steps.addLast(step) }
    }

    fun enqueueAll(steps: Iterable<CloudStep>) = steps.forEach(::enqueue)

    /** Limpa fila e registros. */
    fun reset() = synchronized(lock) {
        steps.clear()
        _requests.clear()
        _testedKeys.clear()
        _completed = 0
        _cancelled = 0
    }

    override suspend fun generate(request: CloudRequest): CloudResult {
        val step = synchronized(lock) {
            _requests += request
            steps.removeFirstOrNull() ?: CloudStep(defaultResult)
        }
        try {
            if (step.delayMillis > 0) delay(step.delayMillis)
        } catch (e: CancellationException) {
            synchronized(lock) { _cancelled++ }
            throw e
        }
        synchronized(lock) { _completed++ }
        return step.result
    }

    override suspend fun testConnection(apiKey: String): ConnectionTestResult {
        synchronized(lock) { _testedKeys += apiKey }
        return connectionTestResult
    }

    companion object {
        const val DEFAULT_TEXT = "Bah, tchê, tá tudo certo por aqui."
    }
}
