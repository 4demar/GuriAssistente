package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.repository.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.ZoneId

/**
 * Relógio controlado.
 *
 * Sem [elapsedSource], o tempo só anda com [advanceBy]. Com [elapsedSource] (ex.: o
 * `currentTime` do `TestCoroutineScheduler`, via [virtual]), acompanha o tempo virtual.
 * `monotonicMillis()` é o tempo decorrido; `nowMillis()` é [startEpochMillis] + decorrido
 * + ajustes de [setNow].
 */
class FakeClock(
    startEpochMillis: Long = DEFAULT_EPOCH_MILLIS,
    private val zone: ZoneId = DEFAULT_ZONE,
    private val elapsedSource: (() -> Long)? = null,
) : Clock {

    @Volatile private var manualElapsed = 0L
    @Volatile private var wallOffset = startEpochMillis

    private fun elapsed(): Long = (elapsedSource?.invoke() ?: 0L) + manualElapsed

    override fun nowMillis(): Long = wallOffset + elapsed()

    override fun monotonicMillis(): Long = elapsed()

    override fun zone(): ZoneId = zone

    /** Avança relógio de parede e monotônico. */
    fun advanceBy(millis: Long) {
        require(millis >= 0) { "millis deve ser >= 0" }
        manualElapsed += millis
    }

    /** Ajusta só o relógio de parede (o monotônico não muda). */
    fun setNow(epochMillis: Long) {
        wallOffset = epochMillis - elapsed()
    }

    companion object {
        /** 2025-01-15T12:00:00Z. */
        const val DEFAULT_EPOCH_MILLIS = 1_736_942_400_000L
        val DEFAULT_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

        /** Relógio que segue o tempo virtual do [scheduler]. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun virtual(
            scheduler: TestCoroutineScheduler,
            startEpochMillis: Long = DEFAULT_EPOCH_MILLIS,
            zone: ZoneId = DEFAULT_ZONE,
        ) = FakeClock(startEpochMillis, zone) { scheduler.currentTime }
    }
}
