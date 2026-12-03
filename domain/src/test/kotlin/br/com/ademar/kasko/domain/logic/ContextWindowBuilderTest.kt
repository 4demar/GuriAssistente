package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ContextWindowBuilderTest {

    // 1 token por caractere: torna os orçamentos fáceis de calcular.
    private val builder = ContextWindowBuilder { it.length }

    private fun msg(id: Long, role: Role, text: String) =
        ChatMessage(id = id, role = role, text = text, timestampMillis = id, mode = AssistantMode.OFFLINE_EDGE)

    // "Usuário: " = 9 caracteres, "Kasko: " = 7 caracteres.
    private val history = listOf(
        msg(1, Role.USER, "aaaa"),      // 13
        msg(2, Role.ASSISTANT, "bbbb"), // 11
        msg(3, Role.USER, "cc"),        // 11
        msg(4, Role.ASSISTANT, "d"),    // 8
    )

    @Test
    fun `empty history fits with persona and current message`() {
        val result = builder.build("P", emptyList(), "oi", maxTokens = 100, reservedForOutput = 10)
        assertEquals(ContextWindow.Fits(emptyList()), result)
    }

    @Test
    fun `whole history is included in chronological order when it fits`() {
        val result = builder.build("P", history, "oi", maxTokens = 1000, reservedForOutput = 100)
        assertEquals(ContextWindow.Fits(history), result)
    }

    @Test
    fun `oldest messages are dropped first keeping a contiguous recent suffix`() {
        // persona 1 + atual "Usuário: oi" 11 = 12; + 8 + 11 = 31; + 11 = 42; + 13 = 55.
        val result = builder.build("P", history, "oi", maxTokens = 50, reservedForOutput = 5) // orçamento 45
        assertEquals(ContextWindow.Fits(history.takeLast(3)), result)
    }

    @Test
    fun `stops at first message that does not fit even if an older one would`() {
        val withSmallOldest = listOf(msg(0, Role.USER, ""), msg(1, Role.ASSISTANT, "x".repeat(50))) + history.takeLast(1)
        // 12 + 8 = 20; próxima custa 57 e não cabe; a mais antiga (9) caberia, mas não é contígua.
        val result = builder.build("P", withSmallOldest, "oi", maxTokens = 30, reservedForOutput = 0)
        assertEquals(ContextWindow.Fits(withSmallOldest.takeLast(1)), result)
    }

    @Test
    fun `exact budget boundary is inclusive`() {
        // 12 + 8 = 20 exatamente.
        val result = builder.build("P", history, "oi", maxTokens = 21, reservedForOutput = 1)
        assertEquals(ContextWindow.Fits(history.takeLast(1)), result)
    }

    @Test
    fun `persona and message exactly at budget fit with no history`() {
        val result = builder.build("P", history, "oi", maxTokens = 12, reservedForOutput = 0)
        assertEquals(ContextWindow.Fits(emptyList()), result)
    }

    @Test
    fun `persona plus current message too long returns error`() {
        val result = builder.build("P", history, "oi", maxTokens = 15, reservedForOutput = 4) // orçamento 11 < 12
        assertEquals(ContextWindow.PersonaAndMessageTooLong, result)
    }

    @Test
    fun `reserved output larger than max tokens returns error`() {
        val result = builder.build("", emptyList(), "", maxTokens = 10, reservedForOutput = 20)
        assertEquals(ContextWindow.PersonaAndMessageTooLong, result)
    }

    @Test
    fun `formatTurn uses local prompt prefixes`() {
        assertEquals("Usuário: oi", ContextWindowBuilder.formatTurn(Role.USER, "oi"))
        assertEquals("Kasko: olá", ContextWindowBuilder.formatTurn(Role.ASSISTANT, "olá"))
    }
}
