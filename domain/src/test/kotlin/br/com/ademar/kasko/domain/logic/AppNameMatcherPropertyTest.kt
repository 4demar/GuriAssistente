package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.InstalledApp
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Feature: kasko-hybrid-assistant, Property 19: Correspondência de nome de aplicativo
/**
 * **Validates: Requirements 8.2, 8.3, 8.4**
 */
@OptIn(ExperimentalKotest::class)
class AppNameMatcherPropertyTest {

    private val config = PropTestConfig(iterations = 300)

    private val labels = listOf(
        "Câmera", "Câmera Pro", "WhatsApp", "WhatsApp Business", "Spotify", "Configurações",
        "Relógio", "Notas", "Notas Rápidas", "Jogo A", "Jogo B", "Jogo C", "Jogo D", "Jogo E",
        "Jogo F", "Jogo G", "Música", "Mensagens", "Ônibus RS",
    )

    private val queries = labels + listOf("cam", "whats", "jogo", "notas", "o", "ica", "Telegram", "xyz")

    /** Acentos que o gerador pode remover, sem usar o normalizador do código testado. */
    private val unaccent = mapOf(
        'â' to 'a', 'ç' to 'c', 'õ' to 'o', 'ó' to 'o', 'á' to 'a', 'ú' to 'u', 'Ô' to 'O', 'ô' to 'o',
    )

    /** Oráculo independente: minúsculas, sem os acentos do vocabulário, sem espaços nas pontas. */
    private fun key(s: String): String = s.trim().lowercase().map { unaccent[it] ?: unaccent[it.uppercaseChar()]?.lowercaseChar() ?: it }
        .joinToString("")

    /** Varia maiúsculas/minúsculas e acentos caractere a caractere. */
    private fun arbVariant(base: String): Arb<String> = arbitrary {
        base.map { c ->
            val ch = if (Arb.boolean().bind()) unaccent[c] ?: c else c
            if (Arb.boolean().bind()) ch.uppercaseChar() else ch.lowercaseChar()
        }.joinToString("")
    }

    private val arbApps: Arb<List<InstalledApp>> = arbitrary {
        Arb.list(Arb.element(labels), 0..12).bind().mapIndexed { i, l ->
            InstalledApp(arbVariant(l).bind(), "pkg.app$i")
        }
    }

    private val arbSpoken: Arb<String> = arbitrary {
        val pad = Arb.element("", " ", "  ", "\t").bind()
        pad + arbVariant(Arb.element(queries).bind()).bind() + Arb.element("", " ", "   ").bind()
    }

    @Test
    fun `match segue igualdade, depois contem, com no maximo 5 candidatos em ordem alfabetica`() = runTest {
        checkAll(config, arbApps, arbSpoken) { apps, spoken ->
            val q = key(spoken)
            val equal = apps.filter { key(it.label) == q }
            val matches = equal.ifEmpty { apps.filter { key(it.label).contains(q) } }
            val result = AppNameMatcher.match(spoken, apps)
            val msg = "spoken='$spoken' apps=${apps.map { it.label }}"

            when (matches.size) {
                0 -> assertEquals(AppMatch.NotFound(spoken.trim()), result, msg)
                1 -> assertEquals(AppMatch.Single(matches.single()), result, msg)
                else -> {
                    val expected = matches.map { it.label }.sortedWith(AppNameMatcher.ALPHABETICAL)
                        .take(AppNameMatcher.MAX_CANDIDATES)
                    assertEquals(AppMatch.Ambiguous(expected), result, msg)
                    val candidates = (result as AppMatch.Ambiguous).candidates
                    assertTrue(candidates.size <= 5, msg)
                    assertEquals(candidates.map(::key), candidates.map(::key).sorted(), msg)
                }
            }
        }
    }

    @Test
    fun `nome igual a um rotulo unico, com variacoes de caixa, acento e espacos, e Single`() = runTest {
        val apps = labels.mapIndexed { j, l -> InstalledApp(l, "pkg.$j") }
        val arbCase = arbitrary {
            val target = Arb.element(apps).bind()
            target to Arb.element("", " ", "  ").bind() + arbVariant(target.label).bind() + Arb.element("", " ").bind()
        }
        checkAll(config, arbCase) { (target, spoken) ->
            assertEquals(AppMatch.Single(target), AppNameMatcher.match(spoken, apps), spoken)
        }
    }
}
