package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.repository.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Orçamento do Cloud_Timeout (6.3) que só conta tempo ativo: fica pausado enquanto o
 * `ConfirmationGateway` espera o usuário confirmar uma ligação (até 10 s, 16.12).
 *
 * Uso pelo repositório (um objeto por pedido; [run] só pode ser chamado uma vez):
 * ```
 * when (val r = CloudDeadline(clock).run { cloud.generate(...) }) {
 *     is CloudDeadline.Outcome.Completed -> r.value
 *     CloudDeadline.Outcome.TimedOut -> // Fallback_Trigger TIMEOUT; conteúdo tardio descartado
 * }
 * ```
 * O bloco roda com este objeto no `CoroutineContext`; quem espera o usuário (o
 * `CallHandler`) envolve a espera com [pausedIfActive], que não faz nada fora de [run].
 *
 * O tempo ativo é medido por [Clock.monotonicMillis]; a espera usa `delay`/`withTimeoutOrNull`,
 * então em testes o [Clock] deve seguir o tempo virtual (`FakeClock.virtual`).
 * No estouro o bloco é cancelado e [run] devolve [Outcome.TimedOut] em vez de lançar;
 * um resultado que chegue depois do estouro é descartado (6.4). O cancelamento de quem
 * chama continua propagando como `CancellationException`.
 */
class CloudDeadline(
    private val clock: Clock,
    val budgetMillis: Long = CLOUD_TIMEOUT_MILLIS,
) : AbstractCoroutineContextElement(Key) {

    companion object Key : CoroutineContext.Key<CloudDeadline> {
        /** Cloud_Timeout (6.3). */
        const val CLOUD_TIMEOUT_MILLIS = 5_000L

        /**
         * Roda [block] com o [CloudDeadline] do contexto atual pausado. Fora de um
         * [CloudDeadline.run] apenas executa [block].
         */
        suspend fun <T> pausedIfActive(block: suspend () -> T): T =
            currentCoroutineContext()[Key]?.paused(block) ?: block()
    }

    sealed interface Outcome<out T> {
        data class Completed<T>(val value: T) : Outcome<T>
        data object TimedOut : Outcome<Nothing>
    }

    init {
        require(budgetMillis > 0) { "budgetMillis deve ser > 0" }
    }

    private val lock = Any()
    private var started = false
    private var consumedMillis = 0L
    private var segmentStart = 0L
    private var pauseDepth = 0
    private val depthFlow = MutableStateFlow(0)

    /** Tempo ativo já consumido (sem as pausas). */
    fun elapsedActiveMillis(): Long = synchronized(lock) {
        if (!started) 0L
        else if (pauseDepth > 0) consumedMillis
        else consumedMillis + (clock.monotonicMillis() - segmentStart)
    }

    fun remainingMillis(): Long = (budgetMillis - elapsedActiveMillis()).coerceAtLeast(0L)

    val isPaused: Boolean get() = synchronized(lock) { pauseDepth > 0 }

    /** Pausa a contagem. Pausas aninhadas acumulam; cada [pause] pede um [resume]. */
    fun pause() {
        synchronized(lock) {
            if (pauseDepth == 0 && started) consumedMillis += clock.monotonicMillis() - segmentStart
            pauseDepth++
            depthFlow.value = pauseDepth
        }
    }

    /** Desfaz um [pause]. A contagem volta quando a última pausa termina. */
    fun resume() {
        synchronized(lock) {
            check(pauseDepth > 0) { "resume sem pause" }
            pauseDepth--
            if (pauseDepth == 0) segmentStart = clock.monotonicMillis()
            depthFlow.value = pauseDepth
        }
    }

    /** Roda [block] com a contagem pausada; retoma mesmo se [block] falhar ou for cancelado. */
    suspend fun <T> paused(block: suspend () -> T): T {
        pause()
        try {
            return block()
        } finally {
            resume()
        }
    }

    /**
     * Roda [block] com o orçamento de [budgetMillis] de tempo ativo. Exceções de [block]
     * propagam; estouro do orçamento devolve [Outcome.TimedOut].
     */
    suspend fun <T> run(block: suspend () -> T): Outcome<T> {
        synchronized(lock) {
            check(!started) { "CloudDeadline.run só pode ser chamado uma vez" }
            started = true
            consumedMillis = 0L
            segmentStart = clock.monotonicMillis()
        }
        val expired = AtomicBoolean(false)
        return coroutineScope {
            val work = async(this@CloudDeadline) { block() }
            val watchdog = launch {
                awaitExpiry()
                expired.set(true)
                work.cancel(CancellationException("Cloud_Timeout de $budgetMillis ms"))
            }
            try {
                val value = work.await()
                if (expired.get()) Outcome.TimedOut else Outcome.Completed(value)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (expired.get()) Outcome.TimedOut else throw e
            } finally {
                watchdog.cancel()
            }
        }
    }

    /** Suspende até o tempo ativo atingir o orçamento, esperando durante as pausas. */
    private suspend fun awaitExpiry() {
        while (true) {
            if (depthFlow.value > 0) {
                depthFlow.first { it == 0 }
                continue
            }
            val remaining = remainingMillis()
            if (remaining <= 0L) return
            // Acorda no fim do orçamento ou quando uma pausa começar, o que vier antes.
            withTimeoutOrNull(remaining) { depthFlow.first { it > 0 } }
        }
    }
}
