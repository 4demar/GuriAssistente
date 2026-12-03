package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ModelManager

/**
 * Exclui um modelo depois da confirmação no diálogo (12.11). O [ModelManager] descarrega o
 * modelo se estiver em uso e limpa o modelo ativo quando for o excluído.
 */
class DeleteModelUseCase(private val modelManager: ModelManager) {
    suspend operator fun invoke(id: String) = modelManager.delete(id)
}