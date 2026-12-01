package br.com.ademar.guri.domain.usecase

import br.com.ademar.guri.domain.repository.ConversationMemory

/** "Limpar conversa": apaga todas as mensagens armazenadas (10.9). */
class ClearConversationUseCase(private val memory: ConversationMemory) {
    suspend operator fun invoke() = memory.clear()
}