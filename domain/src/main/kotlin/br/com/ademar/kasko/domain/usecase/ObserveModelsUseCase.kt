package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.ModelManager
import kotlinx.coroutines.flow.Flow

/** Lista dos Local_Model_Files importados, com o ativo marcado, para a tela de modelos (12.9, 12.12). */
class ObserveModelsUseCase(private val modelManager: ModelManager) {
    operator fun invoke(): Flow<List<LocalModelInfo>> = modelManager.models
}
