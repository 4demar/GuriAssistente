package br.com.ademar.kasko.domain.logic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TrimMemoryPolicyTest {

    @Test
    fun `maps documented levels`() {
        val expected = mapOf(5 to false, 10 to true, 11 to false, 15 to true, 19 to false, 20 to true, 40 to true, 80 to true)
        expected.forEach { (level, unload) -> assertEquals(unload, TrimMemoryPolicy.shouldUnload(level), "level $level") }
    }
}
