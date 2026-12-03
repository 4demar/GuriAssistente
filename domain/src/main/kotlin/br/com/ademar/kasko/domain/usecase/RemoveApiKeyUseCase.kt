package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ApiKeyStore

/** Remove a API Key salva, depois da confirmação no diálogo feita pela tela (11.7). */
class RemoveApiKeyUseCase(private val store: ApiKeyStore) {
    suspend operator fun invoke() = store.remove()
}