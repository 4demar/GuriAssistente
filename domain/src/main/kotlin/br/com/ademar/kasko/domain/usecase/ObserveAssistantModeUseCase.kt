package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import kotlinx.coroutines.flow.Flow

/** Modo ativo do assistente; o repositório já emite só em mudança (6.7). */
class ObserveAssistantModeUseCase(private val repository: HybridAssistantRepository) {
    operator fun invoke(): Flow<AssistantMode> = repository.assistantMode
}