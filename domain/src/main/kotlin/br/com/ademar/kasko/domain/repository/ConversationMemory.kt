package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.ChatMessage
import kotlinx.coroutines.flow.Flow

interface ConversationMemory {
    /** Ordem cronológica, até [CAPACITY] mensagens. */
    val messages: Flow<List<ChatMessage>>

    /** 10.6; armazenamento corrompido → lista vazia (10.7). */
    suspend fun restore(): List<ChatMessage>

    /** Persiste e corta para [CAPACITY]; falha de gravação → mantém cache em memória (10.8). */
    suspend fun append(message: ChatMessage)

    suspend fun snapshot(): List<ChatMessage>

    /** 10.9. */
    suspend fun clear()

    companion object {
        const val CAPACITY = 10
    }
}
