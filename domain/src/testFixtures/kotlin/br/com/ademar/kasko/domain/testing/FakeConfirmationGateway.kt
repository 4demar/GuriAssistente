package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.domain.repository.Clock
import br.com.ademar.kasko.domain.repository.ConfirmationGateway
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gateway de confirmação simulado.
 *
 * Com [autoOutcome] definido, responde na hora. Com `null`, publica [pending] e aguarda
 * `respond()`; sem resposta em `timeoutMillis` (tempo virtual) devolve TIMEOUT (16.12).
 */
class FakeConfirmationGateway(
    @Volatile var autoOutcome: ConfirmationOutcome? = ConfirmationOutcome.CONFIRMED,
    private val clock: Clock? = null,
) : ConfirmationGateway {

    data class Request(val target: CallTarget, val timeoutMillis: Long)

    private val lock = Any()
    private val _requests = mutableListOf<Request>()
    private val _responses = mutableListOf<ConfirmationOutcome>()
    private var waiting: CompletableDeferred<ConfirmationOutcome>? = null

    private val _pending = MutableStateFlow<PendingConfirmation?>(null)
    override val pending: StateFlow<PendingConfirmation?> = _pending.asStateFlow()

    val requests: List<Request> get() = synchronized(lock) { _requests.toList() }
    val responses: List<ConfirmationOutcome> get() = synchronized(lock) { _responses.toList() }

    override suspend fun requestCallConfirmation(target: CallTarget, timeoutMillis: Long): ConfirmationOutcome {
        synchronized(lock) { _requests += Request(target, timeoutMillis) }
        autoOutcome?.let { return it }
        val deferred = CompletableDeferred<ConfirmationOutcome>()
        synchronized(lock) { waiting = deferred }
        _pending.value = PendingConfirmation(target, (clock?.nowMillis() ?: 0L) + timeoutMillis)
        return try {
            withTimeoutOrNull(timeoutMillis) { deferred.await() } ?: ConfirmationOutcome.TIMEOUT
        } finally {
            synchronized(lock) { if (waiting === deferred) waiting = null }
            _pending.value = null
        }
    }

    override fun respond(outcome: ConfirmationOutcome) {
        val target = synchronized(lock) {
            _responses += outcome
            waiting
        }
        target?.complete(outcome)
    }
}
