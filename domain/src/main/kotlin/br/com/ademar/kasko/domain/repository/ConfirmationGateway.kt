package br.com.ademar.guri.domain.repository

import br.com.ademar.guri.domain.model.CallTarget
import br.com.ademar.guri.domain.model.PendingConfirmation
import kotlinx.coroutines.flow.StateFlow

/** Ponte entre o executor de ações e a UI para confirmar ligações (16.11, 16.12). */
interface ConfirmationGateway {
    val pending: StateFlow<PendingConfirmation?>

    suspend fun requestCallConfirmation(target: CallTarget, timeoutMillis: Long = 10_000): ConfirmationOutcome

    fun respond(outcome: ConfirmationOutcome)
}

enum class ConfirmationOutcome { CONFIRMED, DECLINED, TIMEOUT }
