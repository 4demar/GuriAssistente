package br.com.ademar.kasko.data.device

import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.domain.repository.Clock
import br.com.ademar.kasko.domain.repository.ConfirmationGateway
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ponte entre o executor de ações e a UI para confirmar ligações (16.11, 16.12).
 *
 * - [requestCallConfirmation] publica a ligação em [pending] e suspende até a UI chamar
 *   [respond] ou até `timeoutMillis` passar (padrão 10 s), quando devolve TIMEOUT.
 * - Só existe uma confirmação ativa. Um novo pedido substitui o anterior, que termina
 *   como DECLINED: nunca se liga sem um "sim" explícito para aquele pedido.
 * - [respond] sem pedido ativo (resposta atrasada, toque duplo) é ignorado.
 * - [pending] volta a `null` ao responder, ao expirar, ao substituir ou ao cancelar a
 *   coroutine que pediu a confirmação.
 *
 * O `CloudDeadline` pausa enquanto esta chamada está suspensa; isso é feito por quem
 * chama, em volta de [requestCallConfirmation].
 */
@Singleton
class ConfirmationGatewayImpl @Inject constructor(
    private val clock: Clock,
) : ConfirmationGateway {

    private class Request(
        val confirmation: PendingConfirmation,
        val result: CompletableDeferred<ConfirmationOutcome> = CompletableDeferred(),
    )

    private val lock = Any()
    private var current: Request? = null

    private val _pending = MutableStateFlow<PendingConfirmation?>(null)
    override val pending: StateFlow<PendingConfirmation?> = _pending.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun requestCallConfirmation(target: CallTarget, timeoutMillis: Long): ConfirmationOutcome {
        require(timeoutMillis > 0) { "timeoutMillis deve ser > 0" }
        val request = Request(PendingConfirmation(target, clock.nowMillis() + timeoutMillis))
        val previous = synchronized(lock) {
            val old = current
            current = request
            _pending.value = request.confirmation
            old
        }
        previous?.result?.complete(ConfirmationOutcome.DECLINED)
        try {
            withTimeoutOrNull(timeoutMillis) { request.result.await() }
            // Se a resposta chegou junto com o prazo, vale a que completou primeiro o Deferred.
            request.result.complete(ConfirmationOutcome.TIMEOUT)
            return request.result.getCompleted()
        } finally {
            clearIfCurrent(request)
        }
    }

    override fun respond(outcome: ConfirmationOutcome) {
        val request = synchronized(lock) {
            val active = current ?: return
            current = null
            _pending.value = null
            active
        }
        request.result.complete(outcome)
    }

    private fun clearIfCurrent(request: Request) {
        synchronized(lock) {
            if (current === request) {
                current = null
                _pending.value = null
            }
        }
    }
}
