package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ApiKeyState
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import kotlinx.coroutines.flow.Flow

/** Estado da API Key salva (ausente, mascarada ou corrompida) para a tela de configuração (11.2, 11.7). */
class ObserveApiKeyStateUseCase(private val store: ApiKeyStore) {
    operator fun invoke(): Flow<ApiKeyState> = store.state
}
