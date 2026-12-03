package br.com.ademar.kasko.domain.logic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class ApiKeyValidatorTest {

    @Test
    fun `trims and accepts a normal key`() {
        assertEquals(ApiKeyValidation.Valid("AIzaSyAbc123"), ApiKeyValidator.validate("  AIzaSyAbc123\n\t"))
    }

    @Test
    fun `empty or blank input is Empty`() {
        assertEquals(ApiKeyValidation.Empty, ApiKeyValidator.validate(""))
        assertEquals(ApiKeyValidation.Empty, ApiKeyValidator.validate("   \t\n "))
    }

    @Test
    fun `256 characters is valid and 257 is TooLong`() {
        val max = "a".repeat(256)
        assertEquals(ApiKeyValidation.Valid(max), ApiKeyValidator.validate(max))
        assertEquals(ApiKeyValidation.TooLong, ApiKeyValidator.validate("a".repeat(257)))
    }

    @Test
    fun `length limit applies after trimming`() {
        val max = "b".repeat(256)
        assertEquals(ApiKeyValidation.Valid(max), ApiKeyValidator.validate("   $max   "))
    }

    @Test
    fun `Valid toString does not expose the key`() {
        assertFalse(ApiKeyValidation.Valid("secret-key").toString().contains("secret-key"))
    }
}

class ApiKeyMaskerTest {

    @Test
    fun `long key shows only the last 4 characters`() {
        assertEquals("••••••••5678", ApiKeyMasker.mask("abcdefgh5678"))
    }

    @Test
    fun `short keys reveal at most half`() {
        assertEquals("", ApiKeyMasker.mask(""))
        assertEquals("•", ApiKeyMasker.mask("a"))
        assertEquals("•b", ApiKeyMasker.mask("ab"))
        assertEquals("••cd", ApiKeyMasker.mask("abcd"))
        assertEquals("••••efgh", ApiKeyMasker.mask("abcdefgh"))
        assertEquals("••••efg", ApiKeyMasker.mask("abcdefg"))
    }

    @Test
    fun `mask keeps the same length`() {
        listOf(0, 1, 3, 9, 256).forEach { n ->
            assertEquals(n, ApiKeyMasker.mask("x".repeat(n)).length)
        }
    }
}
