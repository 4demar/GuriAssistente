package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role

/** Resultado da montagem da janela de contexto do modelo local (7.7, 7.11). */
sealed interface ContextWindow {
    /** Persona e mensagem atual cabem; [included] é o sufixo mais recente do histórico, em ordem cronológica. */
    data class Fits(val included: List<ChatMessage>) : ContextWindow

    /** Persona + mensagem atual sozinhas já excedem o orçamento (7.11). */
    data object PersonaAndMessageTooLong : ContextWindow
}

/**
 * Decide quais mensagens do histórico entram no prompt local (7.7, 10.5).
 *
 * Contagem de tokens (consistente com o formato de turnos do prompt local
 * `<persona>\n\nUsuário: ...\nKasko: ...`):
 * - persona: `tokenCounter(persona)`;
 * - mensagem atual: `tokenCounter(formatTurn(Role.USER, current))`;
 * - cada mensagem do histórico: `tokenCounter(formatTurn(message.role, message.text))`.
 *
 * Separadores entre turnos não são contados; quem monta o prompt deve considerá-los
 * dentro de `reservedForOutput` se o tokenizador os contar. Contagens negativas são tratadas como 0.
 *
 * Orçamento = `maxTokens - reservedForOutput`. Persona e mensagem atual são sempre incluídas;
 * em seguida, o histórico é percorrido da mais recente para a mais antiga e para na primeira
 * mensagem que não couber (sufixo contíguo; as mais antigas são descartadas primeiro).
 */
class ContextWindowBuilder(private val tokenCounter: (String) -> Int) {

    fun build(
        persona: String,
        history: List<ChatMessage>,
        current: String,
        maxTokens: Int,
        reservedForOutput: Int,
    ): ContextWindow {
        val budget = maxTokens.toLong() - reservedForOutput.toLong()
        var used = count(persona) + count(formatTurn(Role.USER, current))
        if (used > budget) return ContextWindow.PersonaAndMessageTooLong

        var firstIncluded = history.size
        for (index in history.indices.reversed()) {
            val message = history[index]
            val cost = count(formatTurn(message.role, message.text))
            if (used + cost > budget) break
            used += cost
            firstIncluded = index
        }
        return ContextWindow.Fits(history.subList(firstIncluded, history.size).toList())
    }

    private fun count(text: String): Long = tokenCounter(text).coerceAtLeast(0).toLong()

    companion object {
        const val USER_PREFIX = "Usuário: "
        const val ASSISTANT_PREFIX = "Kasko: "

        /** Formata um turno do prompt local; usado tanto na contagem quanto na montagem do prompt. */
        fun formatTurn(role: Role, text: String): String = when (role) {
            Role.USER -> USER_PREFIX + text
            Role.ASSISTANT -> ASSISTANT_PREFIX + text
        }
    }
}
