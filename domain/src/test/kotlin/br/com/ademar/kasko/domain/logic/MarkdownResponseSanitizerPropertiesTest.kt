package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.testing.arb.arbChatText
import br.com.ademar.kasko.domain.testing.arb.arbMarkdownFreeText
import br.com.ademar.kasko.domain.testing.arb.arbUnicodeText
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

@OptIn(ExperimentalKotest::class)
class MarkdownResponseSanitizerPropertiesTest {

    private val sanitizer = MarkdownResponseSanitizer()
    private val config = PropTestConfig(iterations = 300)

    /** Texto decorado com Markdown e as palavras originais, na ordem. */
    private data class Decorated(val markdown: String, val words: List<String>)

    private val letterWords = listOf(
        "bah", "tchê", "guri", "chimarrão", "tri", "legal", "Porto", "Alegre", "previsão", "ação",
        "você", "não", "está", "café", "pão", "água", "às", "três", "coração", "ônibus", "Ñandú", "É",
    )

    /**
     * Palavra com letras (acentos inclusos), dígitos ou pontuação comum no fim. Números nunca levam
     * pontuação, para que "10." ou "10)" no início da linha não virem marcador de lista.
     */
    private val arbWord: Arb<String> = Arb.choice(
        arbitrary { Arb.element(letterWords).bind() + Arb.element("", "", "", ",", ".", "!", "?", ";", ":").bind() },
        Arb.int(0..999).map { it.toString() },
    )

    private fun decorateInline(word: String, slug: String): Arb<String> = arbitrary {
        val inner = when (Arb.int(0..5).bind()) {
            0 -> "`$word`"
            1 -> "[$word](https://exemplo.com/$slug?q=1)"
            else -> word
        }
        when (Arb.int(0..7).bind()) {
            0 -> "**$inner**"
            1 -> "*$inner*"
            2 -> "__${inner}__"
            3 -> "_${inner}_"
            else -> inner
        }
    }

    private val arbDecorated: Arb<Decorated> = arbitrary {
        val lines = mutableListOf<String>()
        val words = mutableListOf<String>()
        var slug = 0
        repeat(Arb.int(1..6).bind()) {
            val lineWords = Arb.list(arbWord, 1..6).bind()
            words += lineWords
            val inline = lineWords.map { decorateInline(it, "p${slug++}").bind() }
            when (Arb.int(0..6).bind()) {
                0 -> lines += "#".repeat(Arb.int(1..6).bind()) + " " + inline.joinToString(" ")
                1 -> lines += Arb.element("", "  ").bind() + Arb.element("-", "*", "+", "•").bind() + " " + inline.joinToString(" ")
                2 -> lines += "${Arb.int(1..20).bind()}${Arb.element(".", ")").bind()} " + inline.joinToString(" ")
                3 -> {
                    lines += "| " + inline.joinToString(" | ") + " |"
                    if (Arb.boolean().bind()) lines += List(inline.size) { Arb.element("---", ":---:", "----:").bind() }.joinToString("|", "|", "|")
                }
                4 -> {
                    lines += "```" + Arb.element("", "kotlin", "json").bind()
                    lines += lineWords.joinToString(" ")
                    lines += "```"
                }
                else -> lines += inline.joinToString(" ")
            }
        }
        Decorated(lines.joinToString("\n"), words)
    }

    private val markdownChars = "*_`|#[]()•"

    private fun wordsOf(text: String): List<String> = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }

    // Feature: kasko-hybrid-assistant, Property 2: Sanitizador remove Markdown preservando as palavras
    // Validates: Requirements 1.6
    @Test
    fun `sanitizador remove Markdown preservando as palavras`() = runTest {
        checkAll(config, arbDecorated) { (markdown, words) ->
            val result = sanitizer.sanitize(markdown)
            assertFalse(MarkdownDetector.containsMarkdown(result), "Markdown restante em: $result\nentrada: $markdown")
            assertFalse(result.any { it in markdownChars }, "marcador restante em: $result\nentrada: $markdown")
            assertFalse("https://" in result, "endereço de link restante em: $result\nentrada: $markdown")
            assertEquals(words, wordsOf(result), "entrada: $markdown")
        }
    }

    /** Sopa de caracteres com muita marcação, para estressar a idempotência. */
    private val arbMarkdownSoup: Arb<String> =
        Arb.list(
            Arb.element(
                "*", "**", "_", "__", "`", "```", "#", "## ", "|", "---", "-", " - ", "1.", "2)", "[", "]", "(", ")",
                "](", "~~~", " ", "  ", "\t", "\n", "a", "bah", "ção", "9", ".", ",", "🧉", "•",
            ),
            1..40,
        ).map { it.joinToString("") }

    // Feature: kasko-hybrid-assistant, Property 3: Sanitizador é identidade em texto sem Markdown e idempotente
    // Validates: Requirements 1.7
    @Test
    fun `sanitizador e identidade em texto sem Markdown`() = runTest {
        val semMarkdown = Arb.choice(arbMarkdownFreeText(), arbUnicodeText().filter { !MarkdownDetector.containsMarkdown(it) })
        checkAll(config, semMarkdown) { t -> assertEquals(t, sanitizer.sanitize(t)) }
    }

    // Feature: kasko-hybrid-assistant, Property 3: Sanitizador é identidade em texto sem Markdown e idempotente
    // Validates: Requirements 1.7
    @Test
    fun `sanitizador e idempotente`() = runTest {
        val qualquerTexto = Arb.choice(arbChatText(), arbDecorated.map { it.markdown }, arbMarkdownSoup)
        checkAll(config, qualquerTexto) { x ->
            val once = sanitizer.sanitize(x)
            assertEquals(once, sanitizer.sanitize(once), "entrada: $x")
        }
    }
}
