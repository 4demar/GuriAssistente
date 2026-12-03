package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.logic.CloudDeadline.Outcome
import br.com.ademar.kasko.domain.testing.FakeClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@OptIn(ExperimentalCoroutinesApi::class)
class CloudDeadlineTest {

    private fun TestScope.deadline() = CloudDeadline(FakeClock.virtual(testScheduler))

    @Test
    fun `block finishing in 4900 ms completes`() = runTest {
        val result = deadline().run { delay(4_900); "ok" }
        assertEquals(Outcome.Completed("ok"), result)
        assertEquals(4_900, testScheduler.currentTime)
    }

    @Test
    fun `block taking 5100 ms times out at 5000 ms and is cancelled`() = runTest {
        var finished = false
        var cancelled = false
        val result = deadline().run {
            try {
                delay(5_100)
                finished = true
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        assertEquals(Outcome.TimedOut, result)
        assertEquals(5_000, testScheduler.currentTime)
        assertFalse(finished)
        assertTrue(cancelled)
    }

    @Test
    fun `10 s pause in the middle is not counted`() = runTest {
        val d = deadline()
        val result = d.run {
            delay(3_000)
            CloudDeadline.pausedIfActive { delay(10_000) }
            delay(1_900)
            "ok"
        }
        assertEquals(Outcome.Completed("ok"), result)
        assertEquals(14_900, testScheduler.currentTime)
        assertEquals(4_900, d.elapsedActiveMillis())
    }

    @Test
    fun `active time after a pause still expires the budget`() = runTest {
        val result = deadline().run {
            delay(3_000)
            CloudDeadline.pausedIfActive { delay(10_000) }
            delay(2_100)
            "late"
        }
        assertEquals(Outcome.TimedOut, result)
        assertEquals(15_000, testScheduler.currentTime)
    }

    @Test
    fun `nested pauses resume counting only after the outer one ends`() = runTest {
        val d = deadline()
        val result = d.run {
            delay(1_000)
            d.paused {
                delay(2_000)
                d.paused { delay(3_000) }
                assertTrue(d.isPaused)
                delay(4_000)
            }
            assertFalse(d.isPaused)
            delay(3_900)
            "ok"
        }
        assertEquals(Outcome.Completed("ok"), result)
        assertEquals(4_900, d.elapsedActiveMillis())
        assertEquals(13_900, testScheduler.currentTime)
    }

    @Test
    fun `pause longer than the budget does not time out`() = runTest {
        val gate = CompletableDeferred<String>()
        val d = deadline()
        val running = async { d.run { CloudDeadline.pausedIfActive { gate.await() } } }
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(d.isPaused)
        gate.complete("sim")
        assertEquals(Outcome.Completed("sim"), running.await())
    }

    @Test
    fun `pausedIfActive outside run just executes the block`() = runTest {
        assertEquals(7, CloudDeadline.pausedIfActive { 7 })
    }

    @Test
    fun `caller cancellation propagates instead of TimedOut`() = runTest {
        var blockCancelled = false
        val running = async {
            deadline().run {
                try {
                    awaitCancellation()
                } finally {
                    blockCancelled = true
                }
            }
        }
        advanceTimeBy(1_000)
        running.cancel()
        assertThrows<CancellationException> { running.await() }
        assertTrue(blockCancelled)
        assertEquals(1_000, testScheduler.currentTime)
    }

    @Test
    fun `exceptions from the block propagate`() = runTest {
        val error = assertThrows<IllegalStateException> {
            deadline().run { delay(100); error("boom") }
        }
        assertEquals("boom", error.message)
    }

    @Test
    fun `run can only be called once`() = runTest {
        val d = deadline()
        d.run { }
        assertThrows<IllegalStateException> { d.run { } }
    }
}
