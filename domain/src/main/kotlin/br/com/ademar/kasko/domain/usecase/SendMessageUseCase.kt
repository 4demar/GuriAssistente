package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository

/**
 * Envia um pedido do usuário ao [HybridAssistantRepository] (2.2, 2.7).
 *
 * Apara o texto; se sobrar vazio, nada é enviado e retorna `null`. Caso contrário, chama
 * `send` exatamente uma vez com o texto aparado e devolve a única resposta do repositório (6.15).
 */
class SendMessageUseCase(private val repository: HybridAssistantRepository) {
    suspend operator fun invoke(text: String): AssistantReply? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return repository.send(trimmed)
    }
}