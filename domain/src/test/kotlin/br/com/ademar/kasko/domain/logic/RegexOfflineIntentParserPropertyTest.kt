package br.com.ademar.kasko.domain.logic

import io.kotest.common.ExperimentalKotest
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.take
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

@OptIn(ExperimentalKotest::class)
class RegexOfflineIntentParserPropertyTest {

    private val parser = RegexOfflineIntentParser()
    private val now = LocalDateTime.of(2025, 3, 10, 14, 50)

    // Feature: kasko-hybrid-assistant, Property 16: Ida e volta do parser de intenções offline
    /**
     * Para toda Device_Action suportada com parâmetros dentro dos limites, a frase do
     * [PhraseGenerator] (com maiúsculas e acentos variados) volta para a mesma ação e os mesmos
     * parâmetros normalizados.
     *
     * **Validates: Requirements 9.1, 9.2, 9.5, 9.6**
     */
    @Test
    fun `frase gerada volta para a mesma acao e parametros`() = runTest {
        checkAll(PropTestConfig(iterations = 1_000), PhraseGenerator.arbSample()) { sample ->
            assertEquals(ParseResult.Action(sample.expected), parser.parse(sample.text, now), "frase: \"${sample.text}\"")
        }
    }

    @Test
    fun `gerador cobre as 12 Device_Actions`() {
        val tools = PhraseGenerator.arbSample().take(2_000).map { it.expected.toolName }.toSet()
        assertEquals(12, tools.size, tools.toString())
    }
}
