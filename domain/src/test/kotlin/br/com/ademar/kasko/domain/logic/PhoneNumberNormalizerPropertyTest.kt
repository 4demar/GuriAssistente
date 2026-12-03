package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.testing.arb.BRAZIL_COUNTRY_CODE
import br.com.ademar.kasko.domain.testing.arb.arbPhoneSample
import io.kotest.common.ExperimentalKotest
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI

// Feature: kasko-hybrid-assistant, Property 20: Normalização do número para WhatsApp
/**
 * **Validates: Requirements 8.11**
 */
@OptIn(ExperimentalKotest::class)
class PhoneNumberNormalizerPropertyTest {

    private val config = PropTestConfig(iterations = 300)

    @Test
    fun `numero formatado vira so digitos com codigo de pais e gera link wa_me`() = runTest {
        checkAll(config, arbPhoneSample()) { sample ->
            val msg = "raw='${sample.raw}'"
            val result = PhoneNumberNormalizer.toWhatsAppNumber(sample.raw, BRAZIL_COUNTRY_CODE)
            assertNotNull(result, msg)
            result!!
            assertTrue(result.isNotEmpty() && result.all { it in '0'..'9' }, msg)
            assertFalse('+' in result, msg)
            assertTrue(result.startsWith(sample.countryCode), msg)
            if (!sample.hadCountryCode) assertTrue(result.startsWith(BRAZIL_COUNTRY_CODE), msg)
            assertEquals(sample.expectedDigits, result, msg)

            val link = "https://wa.me/$result"
            val uri = URI(link)
            assertEquals("wa.me", uri.host, msg)
            assertEquals("/$result", uri.path, msg)
        }
    }
}
