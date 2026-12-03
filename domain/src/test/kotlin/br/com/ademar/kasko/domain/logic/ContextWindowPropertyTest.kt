package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.testing.arb.arbChatHistory
import br.com.ademar.kasko.domain.testing.arb.arbChatText
import br.com.ademar.kasko.domain.testing.arb.arbPlainSentence
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Feature: kasko-hybrid-assistant, Property 13: Janela de contexto local
/**
 * Para qualquer persona, mensagem atual, histórico e limite de tokens: se persona + mensagem atual
 * couberem, o resultado inclui um sufixo contíguo do histórico em ordem cronológica, cujo total cabe
 * no limite e tal que a próxima mensagem mais antiga não caberia; senão, `PersonaAndMessageTooLong`
 * e a memória (histórico) não muda.
 *
 * **Validates: Requirements 7.7, 7.11, 10.5**
 */
@OptIn(ExperimentalKotest::class)
class ContextWindowPropertyTest {

    /** Contador determinístico simples: 1 token por caractere. */
    private val tokens: (String) -> Int = { it.length }
    private val builder = ContextWindowBuilder(tokens)

    private fun turnCost(m: ChatMessage): Int = tokens(ContextWindowBuilder.formatTurn(m.role, m.text))

    private data class Sample(
        val persona: String,
        val history: List<ChatMessage>,
        val current: String,
        val maxTokens: Int,
        val reserved: Int,
    )

    /** Limites concentrados perto dos pontos de corte (custo fixo e somas de sufixos do histórico). */
    private val arbSample: Arb<Sample> = arbitrary {
        val persona = arbPlainSentence(0..30).bind()
        val history = arbChatHistory(0..15).bind()
        val current = arbChatText().bind()
        val reserved = Arb.int(0..200).bind()
        val fixed = tokens(persona) + tokens(ContextWindowBuilder.formatTurn(Role.USER, current))
        val suffixSums = history.reversed().runningFold(0) { acc, m -> acc + turnCost(m) }
        val budget = Arb.choice(
            Arb.int(fixed - 3..fixed + 3),
            arbitrary { fixed + suffixSums[Arb.int(suffixSums.indices).bind()] + Arb.int(-1..1).bind() },
            Arb.int(0..fixed + suffixSums.last() + 20),
        ).bind()
        Sample(persona, history, current, budget + reserved, reserved)
    }

    @Test
    fun `context window keeps the largest fitting recent suffix or reports too long`(): Unit = runBlocking {
        checkAll(PropTestConfig(iterations = 1_000), arbSample) { (persona, history, current, maxTokens, reserved) ->
            val snapshot = history.toList()
            val budget = maxTokens - reserved
            val fixed = tokens(persona) + tokens(ContextWindowBuilder.formatTurn(Role.USER, current))

            val result = builder.build(persona, history, current, maxTokens, reserved)

            assertEquals(snapshot, history) { "histórico foi alterado" }
            if (fixed > budget) {
                assertEquals(ContextWindow.PersonaAndMessageTooLong, result) { "fixed=$fixed budget=$budget" }
            } else {
                assertTrue(result is ContextWindow.Fits) { "esperado Fits; fixed=$fixed budget=$budget, obtido $result" }
                val included = (result as ContextWindow.Fits).included
                val k = included.size
                assertTrue(k <= history.size)
                assertEquals(history.takeLast(k), included) { "não é sufixo contíguo em ordem cronológica" }
                val total = fixed + included.sumOf(::turnCost)
                assertTrue(total <= budget) { "total=$total excede budget=$budget" }
                if (k < history.size) {
                    val nextOlder = history[history.size - k - 1]
                    assertTrue(total + turnCost(nextOlder) > budget) {
                        "a próxima mais antiga (custo ${turnCost(nextOlder)}) caberia: total=$total budget=$budget"
                    }
                }
            }
        }
    }
}
