package br.com.ademar.kasko.data.device

import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import br.com.ademar.kasko.domain.testing.FakeClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 16.11, 16.12 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfirmationGatewayImplTest {

    private val maria = CallTarget(displayName = "Maria", number = "+5551999990000")
    private val joao = CallTarget(displayName = "João", number = "+5551988880000")

    private fun TestScope.gateway() = ConfirmationGatewayImpl(FakeClock.virtual(testScheduler))

    @Test
    fun `publica pending com prazo de 10 s e devolve CONFIRMED`() = runTest {
        val gateway = gateway()
        val result = async { gateway.requestCallConfirmation(maria) }
        runCurrent()

        assertEquals(PendingConfirmation(maria, FakeClock.DEFAULT_EPOCH_MILLIS + 10_000), gateway.pending.value)

        gateway.respond(ConfirmationOutcome.CONFIRMED)
        assertNull(gateway.pending.value)
        assertEquals(ConfirmationOutcome.CONFIRMED, result.await())
    }

    @Test
    fun `recusa devolve DECLINED e limpa pending`() = runTest {
        val gateway = gateway()
        val result = async { gateway.requestCallConfirmation(maria) }
        runCurrent()
        advanceTimeBy(3_000)

        gateway.respond(ConfirmationOutcome.DECLINED)

        assertEquals(ConfirmationOutcome.DECLINED, result.await())
        assertNull(gateway.pending.value)
    }

    @Test
    fun `sem resposta em 10 s devolve TIMEOUT`() = runTest {
        val gateway = gateway()
        val result = async { gateway.requestCallConfirmation(maria) }
        runCurrent()

        advanceTimeBy(9_999)
        runCurrent()
        assertFalse(result.isCompleted)

        advanceTimeBy(2)
        runCurrent()
        assertTrue(result.isCompleted)
        assertEquals(ConfirmationOutcome.TIMEOUT, result.await())
        assertNull(gateway.pending.value)
    }

    @Test
    fun `cancelar quem pediu limpa pending`() = runTest {
        val gateway = gateway()
        val job = async { gateway.requestCallConfirmation(maria) }
        runCurrent()
        assertEquals(maria, gateway.pending.value?.target)

        job.cancel()
        runCurrent()

        assertNull(gateway.pending.value)
    }

    @Test
    fun `resposta sem pedido ativo é ignorada e não vaza para o próximo pedido`() = runTest {
        val gateway = gateway()
        val first = async { gateway.requestCallConfirmation(maria) }
        runCurrent()
        advanceTimeBy(10_001)
        assertEquals(ConfirmationOutcome.TIMEOUT, first.await())

        gateway.respond(ConfirmationOutcome.CONFIRMED) // atrasada

        val second = async { gateway.requestCallConfirmation(joao) }
        runCurrent()
        assertEquals(joao, gateway.pending.value?.target)
        advanceTimeBy(10_001)
        assertEquals(ConfirmationOutcome.TIMEOUT, second.await())
    }

    @Test
    fun `novo pedido substitui o anterior, que termina como DECLINED`() = runTest {
        val gateway = gateway()
        val first = async(start = CoroutineStart.UNDISPATCHED) { gateway.requestCallConfirmation(maria) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { gateway.requestCallConfirmation(joao) }

        assertEquals(ConfirmationOutcome.DECLINED, first.await())
        assertEquals(joao, gateway.pending.value?.target)

        gateway.respond(ConfirmationOutcome.CONFIRMED)
        assertEquals(ConfirmationOutcome.CONFIRMED, second.await())
        assertNull(gateway.pending.value)
    }
}
