package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ModelManager

/**
 * Marca um modelo como ativo (12.10). O [ModelManager] persiste a escolha e descarrega o
 * modelo carregado antes.
 */
class SetActiveModelUseCase(private val modelManager: ModelManager) {
    suspend operator fun invoke(id: String) = modelManager.setActive(id)
}