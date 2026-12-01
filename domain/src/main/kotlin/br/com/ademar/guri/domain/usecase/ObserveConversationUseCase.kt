package br.com.ademar.guri.domain.usecase

import br.com.ademar.guri.domain.model.ChatMessage
import br.com.ademar.guri.domain.repository.ConversationMemory
import kotlinx.coroutines.flow.Flow

/** Histórico da conversa em ordem cronológica, até 10 mensagens (10.3, 10.4). */
class ObserveConversationUseCase(private val memory: ConversationMemory) {
    operator fun invoke(): Flow<List<ChatMessage>> = memory.messages
}