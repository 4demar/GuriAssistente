package br.com.ademar.guri.voice.wakeword

import br.com.ademar.guri.domain.voice.WakePhrase
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** Validates: Requirements 3.1 */
class WakePhraseMatcherTest {

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "ei guri|EI_GURI",
            "Ei, Guri!|EI_GURI",
            "EI GURI|EI_GURI",
            "  ei    guri  |EI_GURI",
            "e guri|E_GURI",
            "É, guri|E_GURI",
            "hey guri|HEY_GURI",
            "Hey, Guri?|HEY_GURI",
            "fala guri|FALA_GURI",
            "Fála, Gurí...|FALA_GURI",
            "fala guri que horas são|FALA_GURI",
            "olha ei guri liga a lanterna|EI_GURI",
            "Êi-Gurí!!!|EI_GURI",
            "HÊY GÚRI|HEY_GURI",
            "FALA... GURI|FALA_GURI",
        ],
    )
    fun `matches wake phrases ignoring case, accents, punctuation and spacing`(text: String, expected: WakePhrase) {
        assertEquals(expected, WakePhraseMatcher.match(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "   ",
            "guri",
            "ei guria",
            "fala gurizada",
            "falar guri",
            "eis guri",
            "heyguri",
            "ei gurizinho",
            "fala comigo",
            "o guri chegou",
            "e aí guri",
            "eiguri",
            "hey",
        ],
    )
    fun `does not match other phrases`(text: String) {
        assertNull(WakePhraseMatcher.match(text))
    }

    @Test
    fun `returns the phrase that appears first in the text`() {
        assertEquals(WakePhrase.FALA_GURI, WakePhraseMatcher.match("fala guri, ei guri"))
    }

    @Test
    fun `matchAny checks every recognizer hypothesis`() {
        val candidates = listOf("e aí gurizada", "hey guri")
        assertEquals(WakePhrase.HEY_GURI, WakePhraseMatcher.matchAny(candidates))
        assertNull(WakePhraseMatcher.matchAny(listOf("guria", "fala gurizada")))
    }

    @Test
    fun `phrase embedded among arbitrary words is always detected`() = runTest {
        val fillers = Arb.list(Arb.element("liga", "a", "lanterna", "por", "favor", "olha", "tchê", "bah"), 0..4)
        checkAll(PropTestConfig(iterations = 100), Arb.element(WakePhrase.entries), fillers, fillers) { phrase, before, after ->
            val text = (before + phrase.normalized.uppercase() + after).joinToString(", ")
            assertEquals(phrase, WakePhraseMatcher.match(text))
        }
    }
}
