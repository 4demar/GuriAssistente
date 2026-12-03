package br.com.ademar.kasko.domain.repository

import kotlinx.coroutines.flow.Flow

interface ApiKeyStore {
    val state: Flow<ApiKeyState>

    /** Apara e valida antes de cifrar; falha mantém a chave anterior (11.5, 11.6, 11.9). */
    suspend fun save(rawKey: String): ApiKeySaveResult

    /** Falha de decifragem apaga o valor armazenado e retorna [ApiKeyReadResult.Corrupted] (16.10). */
    suspend fun read(): ApiKeyReadResult

    /** 11.7. */
    suspend fun remove()
}

sealed interface ApiKeyState {
    data object None : ApiKeyState
    data class Present(val masked: String) : ApiKeyState
    data object Corrupted : ApiKeyState
}

sealed interface ApiKeySaveResult {
    data class Saved(val masked: String) : ApiKeySaveResult

    /** Valor vazio após aparar (11.6). */
    data object Empty : ApiKeySaveResult

    /** Mais de 256 caracteres após aparar (11.6). */
    data object TooLong : ApiKeySaveResult

    /** Erro do Keystore ou da criptografia; chave anterior mantida (11.9). */
    data object StorageFailed : ApiKeySaveResult
}

sealed interface ApiKeyReadResult {
    data class Present(val key: String) : ApiKeyReadResult {
        /** Evita expor a chave em logs (16.2). */
        override fun toString(): String = "Present(key=***)"
    }

    data object None : ApiKeyReadResult
    data object Corrupted : ApiKeyReadResult
}
