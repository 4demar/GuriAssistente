package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.AssistantMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PersonaPromptTest {

    @Test
    fun `online usa exatamente BASE`() {
        assertEquals(PersonaPrompt.BASE, PersonaPrompt.forMode(AssistantMode.ONLINE_CLOUD))
    }

    @Test
    fun `offline apenas acrescenta o sufixo ao final de BASE`() {
        val offline = PersonaPrompt.forMode(AssistantMode.OFFLINE_EDGE)
        assertTrue(offline.startsWith(PersonaPrompt.BASE))
        assertEquals(PersonaPrompt.BASE + PersonaPrompt.OFFLINE_SUFFIX, offline)
        assertTrue(offline.endsWith("Modo local: responda de forma direta."))
    }

    @Test
    fun `BASE contem as instrucoes obrigatorias`() {
        val base = PersonaPrompt.BASE
        listOf(
            "português do Brasil",
            "parceiro, ágil, prestativo e levemente descontraído",
            "sul do Brasil",
            "no máximo 1 gíria",
            "no máximo 3 frases",
            "no máximo 25 palavras",
            "explicação detalhada",
            "sem Markdown",
            "asteriscos",
            "sublinhados",
            "#",
            "marcadores de lista",
            "tabelas",
            "blocos de código",
            "[texto](endereço)",
            "ferramentas",
        ).forEach { trecho ->
            assertTrue(base.contains(trecho), "BASE deveria conter: $trecho")
        }
    }

    @Test
    fun `cada instrucao obrigatoria aparece como frase explicita`() {
        val base = PersonaPrompt.BASE
        mapOf(
            "1.2(a)" to "Responda exclusivamente em português do Brasil",
            "1.2(b)" to "Use um tom parceiro, ágil, prestativo e levemente descontraído",
            "1.2(c)" to "Use expressões naturais do sul do Brasil",
            "1.2(d)" to "no máximo 1 gíria ou expressão regional por resposta",
            "1.3 frases" to "no máximo 3 frases por turno",
            "1.3 palavras" to "cada frase com no máximo 25 palavras",
            "1.3 exceção" to "explicação detalhada",
            "1.4 sem markdown" to "sem Markdown",
            "1.4 asteriscos" to "asteriscos de ênfase",
            "1.4 sublinhados" to "sublinhados de ênfase",
            "1.4 cabeçalhos" to "cabeçalhos iniciados por #",
            "1.4 listas" to "marcadores de lista",
            "1.4 tabelas" to "tabelas",
            "1.4 código" to "blocos de código",
            "1.4 links" to "links no formato [texto](endereço)",
        ).forEach { (req, trecho) ->
            assertTrue(base.contains(trecho), "Req $req: BASE deveria conter \"$trecho\"")
        }
    }

    @Test
    fun `proibicoes de markdown estao na mesma instrucao de proibicao`() {
        val proibicao = PersonaPrompt.BASE.lines().single { it.startsWith("É proibido usar:") }
        listOf("asteriscos", "sublinhados", "#", "marcadores de lista", "tabelas", "blocos de código", "[texto](endereço)")
            .forEach { assertTrue(proibicao.contains(it), "linha de proibição deveria citar: $it") }
    }

    @Test
    fun `sufixo offline nao altera BASE e nao e usado online`() {
        val offline = PersonaPrompt.forMode(AssistantMode.OFFLINE_EDGE)
        assertEquals(PersonaPrompt.BASE, offline.substring(0, PersonaPrompt.BASE.length))
        assertTrue(PersonaPrompt.OFFLINE_SUFFIX.contains("direta"))
        assertTrue(!PersonaPrompt.forMode(AssistantMode.ONLINE_CLOUD).contains(PersonaPrompt.OFFLINE_SUFFIX.trim()))
    }
}
