package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Feature: kasko-hybrid-assistant, Property 24: Validação e máscara da API Key
/**
 * **Validates: Requirements 11.2, 11.5, 11.6**
 */
@OptIn(ExperimentalKotest::class)
class ApiKeyValidationPropertyTest {

    private val config = PropTestConfig(iterations = 300)

    private val keyChars = (('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('-', '_', '.', 'ç', '•', ' ')).map { it.toString() } +
        listOf("🧉", "日")
    private val padding = listOf("", " ", "  ", "\t", "\n", " \t \n")

    /** Corpo com tamanho perto de 0, no meio, ou ao redor do limite de 256, cercado por espaços. */
    private val arbInput: Arb<String> = arbitrary {
        val len = Arb.choice(Arb.int(0..3), Arb.int(4..250), Arb.int(254..260), Arb.int(261..400)).bind()
        val body = Arb.list(Arb.element(keyChars), len..len).bind().joinToString("")
        Arb.element(padding).bind() + body + Arb.element(padding).bind()
    }

    private val arbKey: Arb<String> = arbitrary {
        val len = Arb.choice(Arb.int(0..8), Arb.int(9..256)).bind()
        Arb.list(Arb.element(keyChars), len..len).bind().joinToString("")
    }

    @Test
    fun `validador apara e classifica como EMPTY, TOO_LONG ou Valid`() = runTest {
        checkAll(config, arbInput) { input ->
            val trimmed = input.trim()
            val expected = when {
                trimmed.isEmpty() -> ApiKeyValidation.Empty
                trimmed.length > ApiKeyValidator.MAX_LENGTH -> ApiKeyValidation.TooLong
                else -> ApiKeyValidation.Valid(trimmed)
            }
            assertEquals(expected, ApiKeyValidator.validate(input))
        }
    }

    @Test
    fun `apos rejeicao a chave salva nao muda`() = runTest {
        checkAll(config, arbInput) { input ->
            val store = FakeApiKeyStore(initialKey = "AIzaChaveAnterior123")
            val result = store.save(input)
            if (ApiKeyValidator.validate(input) is ApiKeyValidation.Valid) {
                assertInstanceOf(ApiKeySaveResult.Saved::class.java, result)
                assertEquals(input.trim(), store.storedKey)
            } else {
                assertTrue(result == ApiKeySaveResult.Empty || result == ApiKeySaveResult.TooLong)
                assertEquals("AIzaChaveAnterior123", store.storedKey)
            }
        }
    }

    @Test
    fun `mascara tem o mesmo comprimento e revela no maximo os 4 ultimos caracteres`() = runTest {
        checkAll(config, arbKey) { key ->
            val masked = ApiKeyMasker.mask(key)
            assertEquals(key.length, masked.length, key)
            val hiddenPrefix = (key.length - ApiKeyMasker.MAX_VISIBLE).coerceAtLeast(0)
            assertTrue(masked.take(hiddenPrefix).all { it == ApiKeyMasker.MASK_CHAR }, key)
            val visible = masked.indices.filter { masked[it] != ApiKeyMasker.MASK_CHAR }
            assertTrue(visible.all { it >= hiddenPrefix && masked[it] == key[it] }, key)
        }
    }
}
