package br.com.ademar.kasko.domain.logic

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

// Feature: kasko-hybrid-assistant, Property 27: Formatação de tamanho
/**
 * Para qualquer número de bytes ≥ 0, `SizeFormatter.format` retorna "N MB" (sem casas) quando
 * bytes < 1 GiB e "N,NN GB" (duas casas) quando bytes ≥ 1 GiB, com erro de no máximo meia unidade
 * da última casa.
 *
 * **Validates: Requirements 12.9, 12.12**
 */
@OptIn(ExperimentalKotest::class)
class SizeFormatterPropertyTest {

    private val mib = 1L shl 20
    private val gib = 1L shl 30
    private val maxBytes = 1L shl 50 // 1 PiB: 100 × bytes não estoura Long

    private val mbPattern = Regex("""^(0|[1-9]\d*) MB$""")
    private val gbPattern = Regex("""^(0|[1-9]\d*),(\d{2}) GB$""")

    private val arbBytes: Arb<Long> = Arb.choice(
        Arb.long(gib - 3..gib + 3),
        Arb.long(0L..3L),
        // Perto do ponto de arredondamento de MB (meio MiB).
        arbitrary { Arb.long(0L until 1024L).bind() * mib + mib / 2 + Arb.long(-2L..2L).bind() }
            .let { a -> arbitrary { a.bind().coerceIn(0L, gib - 1) } },
        // Perto do ponto de arredondamento de centésimo de GiB.
        arbitrary {
            val hundredths = Arb.long(100L..10_000L).bind()
            (hundredths * gib + gib / 2) / 100 + Arb.long(-2L..2L).bind()
        },
        Arb.long(0L until gib),
        Arb.long(gib..maxBytes),
    )

    @Test
    fun `format uses the right unit and rounds within half a unit`(): Unit = runBlocking {
        checkAll(PropTestConfig(iterations = 2_000), arbBytes) { bytes ->
            val text = SizeFormatter.format(bytes)
            if (bytes < gib) {
                val match = mbPattern.matchEntire(text)
                assertTrue(match != null) { "bytes=$bytes -> '$text' não é 'N MB'" }
                val n = match!!.groupValues[1].toLong()
                // |n·MiB − bytes| ≤ MiB/2
                assertTrue(abs(n * mib - bytes) * 2 <= mib) { "bytes=$bytes -> '$text' fora de meia unidade" }
            } else {
                val match = gbPattern.matchEntire(text)
                assertTrue(match != null) { "bytes=$bytes -> '$text' não é 'N,NN GB'" }
                val h = match!!.groupValues[1].toLong() * 100 + match.groupValues[2].toLong()
                // |h/100·GiB − bytes| ≤ GiB/200  ⇔  |h·GiB − 100·bytes| ≤ GiB/2
                assertTrue(abs(h * gib - 100 * bytes) * 2 <= gib) { "bytes=$bytes -> '$text' fora de meia unidade" }
            }
        }
    }
}
