package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyStore

/**
 * Salva a API Key digitada (11.3). O [ApiKeyStore] apara, valida (11.6) e mantém a chave
 * anterior em caso de falha (11.9); o resultado é repassado sem alteração.
 */
class SaveApiKeyUseCase(private val store: ApiKeyStore) {
    suspend operator fun invoke(rawKey: String): ApiKeySaveResult = store.save(rawKey)
}