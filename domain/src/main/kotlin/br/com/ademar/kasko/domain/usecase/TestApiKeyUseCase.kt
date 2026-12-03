package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.ConnectionTestResult

/**
 * "Testar conexão" (11.4): usa a chave digitada no campo ou, se o campo estiver vazio após
 * aparar, a chave salva. Nunca grava nem remove a chave salva. O prazo de 15 s (→ "sem rede")
 * é aplicado pelo [CloudLlmDataSource.testConnection].
 */
class TestApiKeyUseCase(
    private val store: ApiKeyStore,
    private val cloud: CloudLlmDataSource,
) {
    suspend operator fun invoke(typedKey: String): TestApiKeyResult {
        val typed = typedKey.trim()
        if (typed.isNotEmpty()) return TestApiKeyResult.Tested(cloud.testConnection(typed))
        return when (val saved = store.read()) {
            is ApiKeyReadResult.Present -> TestApiKeyResult.Tested(cloud.testConnection(saved.key))
            ApiKeyReadResult.None -> TestApiKeyResult.NoKey
            ApiKeyReadResult.Corrupted -> TestApiKeyResult.KeyCorrupted
        }
    }
}

sealed interface TestApiKeyResult {
    /** O pedido mínimo foi feito; [result] é sucesso ou uma categoria de erro (11.4). */
    data class Tested(val result: ConnectionTestResult) : TestApiKeyResult

    /** Campo vazio e nenhuma chave salva: nada foi enviado. */
    data object NoKey : TestApiKeyResult

    /** Campo vazio e a chave salva não pôde ser decifrada; o store já a apagou (16.10). */
    data object KeyCorrupted : TestApiKeyResult
}