package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeyStore

/**
 * Lê a chave salva em texto puro para o controle "revelar", que a mostra só enquanto
 * pressionado (11.2). Chave não decifrável é apagada pelo store e volta como
 * [ApiKeyReadResult.Corrupted] (16.10).
 */
class RevealApiKeyUseCase(private val store: ApiKeyStore) {
    suspend operator fun invoke(): ApiKeyReadResult = store.read()
}
