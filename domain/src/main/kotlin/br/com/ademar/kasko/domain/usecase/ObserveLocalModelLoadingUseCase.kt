package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import kotlinx.coroutines.flow.Flow

/** `true` enquanto o Local_Model_File é carregado; alimenta o estado LOADING_MODEL (7.3). */
class ObserveLocalModelLoadingUseCase(private val repository: HybridAssistantRepository) {
    operator fun invoke(): Flow<Boolean> = repository.localModelLoading
}
