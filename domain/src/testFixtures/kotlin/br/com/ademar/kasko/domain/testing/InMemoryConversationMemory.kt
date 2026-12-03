package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.repository.ConversationMemory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Conversation_Memory em memória com as mesmas regras da implementação real:
 * ordem de inserção, corte nas [capacity] mais recentes e id atribuído quando `id == 0`.
 */
class InMemoryConversationMemory(
    initial: List<ChatMessage> = emptyList(),
    val capacity: Int = ConversationMemory.CAPACITY,
) : ConversationMemory {

    private val lock = Any()
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1
    private val _appended = mutableListOf<ChatMessage>()
    private var _clearCalls = 0
    private var _restoreCalls = 0

    private val state = MutableStateFlow(initial.map(::withId).takeLast(capacity))

    override val messages: StateFlow<List<ChatMessage>> = state.asStateFlow()

    /** Valor atual, sem suspensão. */
    val current: List<ChatMessage> get() = state.value

    /** Mensagens recebidas por `append`, já com id, em ordem (inclui as cortadas). */
    val appended: List<ChatMessage> get() = synchronized(lock) { _appended.toList() }
    val appendCallCount: Int get() = synchronized(lock) { _appended.size }
    val clearCallCount: Int get() = synchronized(lock) { _clearCalls }
    val restoreCallCount: Int get() = synchronized(lock) { _restoreCalls }

    override suspend fun restore(): List<ChatMessage> {
        synchronized(lock) { _restoreCalls++ }
        return state.value
    }

    override suspend fun append(message: ChatMessage) {
        val stored = synchronized(lock) { withId(message).also { _appended += it } }
        state.update { (it + stored).takeLast(capacity) }
    }

    override suspend fun snapshot(): List<ChatMessage> = state.value

    override suspend fun clear() {
        synchronized(lock) { _clearCalls++ }
        state.value = emptyList()
    }

    private fun withId(message: ChatMessage): ChatMessage = synchronized(lock) {
        if (message.id != 0L) message else message.copy(id = nextId++)
    }
}
