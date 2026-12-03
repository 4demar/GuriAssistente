package br.com.ademar.kasko.voice.wakeword

import br.com.ademar.kasko.domain.voice.WakePhrase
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
            "ei kasko|EI_KASKO",
            "Ei, Kasko!|EI_KASKO",
            "EI KASKO|EI_KASKO",
            "  ei    kasko  |EI_KASKO",
            "e kasko|E_KASKO",
            "É, kasko|E_KASKO",
            "hey kasko|HEY_KASKO",
            "Hey, Kasko?|HEY_KASKO",
            "fala kasko|FALA_KASKO",
            "Fála, Kaskó...|FALA_KASKO",
            "fala kasko que horas são|FALA_KASKO",
            "olha ei kasko liga a lanterna|EI_KASKO",
            "Êi-Kásko!!!|EI_KASKO",
            "HÊY KÁSKO|HEY_KASKO",
            "FALA... KASKO|FALA_KASKO",
            "ei casco|EI_KASKO",
            "Ei, Casco!|EI_KASKO",
            "hey kasco|HEY_KASKO",
            "fala casko|FALA_KASKO",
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
            "kasko",
            "casco",
            "ei kaskos",
            "fala kaskinho",
            "falar kasko",
            "eis kasko",
            "heykasko",
            "ei cascos",
            "fala comigo",
            "o kasko chegou",
            "e aí kasko",
            "eikasko",
            "hey",
        ],
    )
    fun `does not match other phrases`(text: String) {
        assertNull(WakePhraseMatcher.match(text))
    }

    @Test
    fun `returns the phrase that appears first in the text`() {
        assertEquals(WakePhrase.FALA_KASKO, WakePhraseMatcher.match("fala kasko, ei kasko"))
    }

    @Test
    fun `matchAny checks every recognizer hypothesis`() {
        val candidates = listOf("e aí cascos", "hey casco")
        assertEquals(WakePhrase.HEY_KASKO, WakePhraseMatcher.matchAny(candidates))
        assertNull(WakePhraseMatcher.matchAny(listOf("kaskos", "fala kaskinho")))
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
