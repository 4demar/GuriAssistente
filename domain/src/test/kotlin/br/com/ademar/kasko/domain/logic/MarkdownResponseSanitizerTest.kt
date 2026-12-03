package br.com.ademar.kasko.domain.logic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MarkdownResponseSanitizerTest {

    private val sanitizer = MarkdownResponseSanitizer()

    private fun assertSanitized(expected: String, input: String) {
        val once = sanitizer.sanitize(input)
        assertEquals(expected, once)
        assertEquals(once, sanitizer.sanitize(once), "deve ser idempotente")
        assertFalse(MarkdownDetector.containsMarkdown(once), "saída não deve conter Markdown")
    }

    @Test
    fun `remove enfase com asteriscos e sublinhados`() {
        assertSanitized("Bah, isso é muito bom mesmo", "Bah, **isso** é *muito* __bom__ _mesmo_")
    }

    @Test
    fun `remove cabecalhos`() {
        assertSanitized("Previsão do tempo\nVai chover.", "## Previsão do tempo\nVai chover.")
    }

    @Test
    fun `remove marcadores de lista com e sem numero`() {
        assertSanitized(
            "Itens:\narroz\nfeijão\npão\nleite",
            "Itens:\n- arroz\n* feijão\n1. pão\n  2) leite",
        )
    }

    @Test
    fun `links viram apenas o texto`() {
        assertSanitized("Veja aqui para saber mais.", "Veja [aqui](https://exemplo.com/x?y=1) para saber mais.")
    }

    @Test
    fun `remove cercas de bloco de codigo mantendo o conteudo`() {
        assertSanitized("Rode isto:\nval x = 1\npronto", "Rode isto:\n```kotlin\nval x = 1\n```\npronto")
    }

    @Test
    fun `remove codigo inline mantendo o conteudo`() {
        assertSanitized("Use o comando ls -la agora", "Use o comando `ls -la` agora")
    }

    @Test
    fun `remove tabelas preservando as palavras`() {
        val tabela = "| Cidade | Temp |\n|---|:---:|\n| Porto Alegre | 20 |"
        assertSanitized("Cidade Temp\nPorto Alegre 20", tabela)
    }

    @Test
    fun `combina marcacoes aninhadas`() {
        assertSanitized("Abre o link já", "- **Abre o [link](http://a.b)** _já_")
    }

    @Test
    fun `texto sem Markdown fica identico inclusive espacos`() {
        val textos = listOf(
            "",
            "Tri legal, tchê!  Já vou ver isso.",
            "  espaços nas bordas  \n\nlinha em branco acima",
            "snake_case e 2 * 3 * 4 continuam",
            "Bateria em 80%. Quer mais alguma coisa?",
        )
        textos.forEach { t ->
            assertFalse(MarkdownDetector.containsMarkdown(t), "não deveria detectar Markdown em: $t")
            assertEquals(t, sanitizer.sanitize(t))
        }
    }

    @Test
    fun `detector reconhece cada elemento de Markdown`() {
        listOf(
            "**a**", "__a__", "*a*", "_a_", "# a", "- a", "1. a",
            "a | b", "|---|---|", "```", "`a`", "[a](b)",
        ).forEach { assertTrue(MarkdownDetector.containsMarkdown(it), "deveria detectar: $it") }
    }

    @Test
    fun `resultado so de marcacao fica vazio`() {
        assertSanitized("", "```\n---\n```")
    }
}
