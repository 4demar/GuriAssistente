package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.AssistantMode.OFFLINE_EDGE
import br.com.ademar.kasko.domain.model.AssistantMode.ONLINE_CLOUD
import br.com.ademar.kasko.domain.model.FallbackCause
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FallbackPolicyTest {

    @Test
    fun `fallback from online arms notice exactly once`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.TIMEOUT)
        assertEquals(OFFLINE_EDGE, p.mode.value)
        assertTrue(p.consumeNotice())
        assertFalse(p.consumeNotice())
    }

    @Test
    fun `new triggers in same offline period do not re-arm notice`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.NO_NETWORK)
        assertTrue(p.consumeNotice())
        p.onFallbackTrigger(FallbackCause.HTTP_503)
        assertFalse(p.consumeNotice())
        assertEquals(OFFLINE_EDGE, p.mode.value)
    }

    @Test
    fun `cloud success ends period and next fallback re-arms notice`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.IO)
        p.onCloudSuccess()
        assertEquals(ONLINE_CLOUD, p.mode.value)
        assertFalse(p.consumeNotice())
        p.onFallbackTrigger(FallbackCause.SSL)
        assertTrue(p.consumeNotice())
    }

    @Test
    fun `repeated triggers before the first offline response still yield a single notice`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.TIMEOUT)
        p.onFallbackTrigger(FallbackCause.NO_NETWORK)
        p.onFallbackTrigger(FallbackCause.HTTP_503)
        assertTrue(p.consumeNotice())
        assertFalse(p.consumeNotice())
    }

    @Test
    fun `notice is re-armed only after recovery, across several periods`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        repeat(3) {
            p.onFallbackTrigger(FallbackCause.TIMEOUT)
            assertTrue(p.consumeNotice())
            p.onFallbackTrigger(FallbackCause.TIMEOUT)
            assertFalse(p.consumeNotice())
            p.onCloudSuccess()
            assertEquals(ONLINE_CLOUD, p.mode.value)
        }
    }

    @Test
    fun `cloud success while online keeps online without notice`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onCloudSuccess()
        assertEquals(ONLINE_CLOUD, p.mode.value)
        assertFalse(p.consumeNotice())
    }

    @Test
    fun `forced offline clears a pending notice even if re-enabled later and ignores triggers while active`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.TIMEOUT)
        p.onForcedOffline(true)
        p.onFallbackTrigger(FallbackCause.NO_NETWORK)
        assertFalse(p.consumeNotice())
        p.onForcedOffline(false)
        assertFalse(p.consumeNotice())
        assertEquals(OFFLINE_EDGE, p.mode.value)
    }

    @Test
    fun `local route without cloud attempt goes offline without notice`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onLocalWithoutCloudAttempt()
        assertEquals(OFFLINE_EDGE, p.mode.value)
        assertFalse(p.consumeNotice())
        p.onFallbackTrigger(FallbackCause.TIMEOUT)
        assertFalse(p.consumeNotice())
    }

    @Test
    fun `forced offline keeps offline edge, clears notice and ignores cloud events`() {
        val p = FallbackPolicy(ONLINE_CLOUD)
        p.onFallbackTrigger(FallbackCause.TIMEOUT)
        p.onForcedOffline(true)
        assertEquals(OFFLINE_EDGE, p.mode.value)
        assertFalse(p.consumeNotice())
        p.onCloudSuccess()
        assertEquals(OFFLINE_EDGE, p.mode.value)
    }

    @Test
    fun `disabling forced offline stays offline until a cloud success`() {
        val p = FallbackPolicy(OFFLINE_EDGE)
        p.onForcedOffline(true)
        p.onForcedOffline(false)
        assertEquals(OFFLINE_EDGE, p.mode.value)
        p.onFallbackTrigger(FallbackCause.NO_NETWORK)
        assertFalse(p.consumeNotice())
        p.onCloudSuccess()
        assertEquals(ONLINE_CLOUD, p.mode.value)
    }
}
