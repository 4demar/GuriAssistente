package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.repository.ConnectivityMonitor
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Conectividade simulada que conta consultas.
 *
 * Toda leitura de `isValidatedInternet.value`, toda coleta de `isValidatedInternet` e toda
 * chamada a `currentStatus()` incrementam [queryCount] (Property 8 exige zero consultas).
 */
class FakeConnectivityMonitor(
    type: NetworkType = NetworkType.WIFI,
    validated: Boolean = type != NetworkType.NONE,
) : ConnectivityMonitor {

    private val status = MutableStateFlow(normalize(type, validated))
    private val validatedFlow = MutableStateFlow(status.value.validated)
    private val _statusQueries = AtomicInteger()
    private val _validatedReads = AtomicInteger()

    override val isValidatedInternet: StateFlow<Boolean> =
        CountingStateFlow(validatedFlow) { _validatedReads.incrementAndGet() }

    /** Chamadas a `currentStatus()`. */
    val statusQueryCount: Int get() = _statusQueries.get()

    /** Leituras de `value` e coletas de `isValidatedInternet`. */
    val validatedReadCount: Int get() = _validatedReads.get()

    /** Total de consultas de rede. */
    val queryCount: Int get() = statusQueryCount + validatedReadCount

    override fun currentStatus(): NetworkStatus {
        _statusQueries.incrementAndGet()
        return status.value
    }

    /** Muda a rede simulada; `validated` é forçado a false quando `type` é NONE (8.6). */
    fun setStatus(type: NetworkType, validated: Boolean = type != NetworkType.NONE) {
        val s = normalize(type, validated)
        status.value = s
        validatedFlow.value = s.validated
    }

    /** Atalho: rede Wi-Fi validada (true) ou nenhuma rede (false). */
    fun setOnline(online: Boolean) = if (online) setStatus(NetworkType.WIFI, true) else setStatus(NetworkType.NONE)

    fun resetCounters() {
        _statusQueries.set(0)
        _validatedReads.set(0)
    }

    private fun normalize(type: NetworkType, validated: Boolean) =
        NetworkStatus(type, validated && type != NetworkType.NONE)
}

@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class CountingStateFlow<T>(
    private val delegate: StateFlow<T>,
    private val onAccess: () -> Unit,
) : StateFlow<T> {
    override val value: T
        get() {
            onAccess()
            return delegate.value
        }
    override val replayCache: List<T> get() = delegate.replayCache
    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        onAccess()
        delegate.collect(collector)
    }
}
