package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.ChatMessage
import kotlinx.coroutines.flow.StateFlow

interface LocalLlmDataSource {
    val isLoading: StateFlow<Boolean>

    /** Há modelo ativo registrado. */
    suspend fun isAvailable(): Boolean

    /** Carga preguiçosa single-flight, com tempo limite de 30 s (7.1, 7.10). */
    suspend fun ensureLoaded(): LocalResult<Unit>

    suspend fun generate(request: LocalRequest): LocalResult<String>

    /** Troca ou exclusão do modelo ativo (12.10, 12.11). */
    suspend fun unload()

    /** Aplica TrimMemoryPolicy; adia o descarregamento se houver inferência em curso (7.4, 7.6). */
    fun onTrimMemory(level: Int)
}

data class LocalRequest(
    val systemInstruction: String,
    val history: List<ChatMessage>,
    val userMessage: String,
)

sealed interface LocalResult<out T> {
    data class Ok<T>(val value: T) : LocalResult<T>
    data class Err(val error: LocalError) : LocalResult<Nothing>
}

sealed interface LocalError {
    data object NoActiveModel : LocalError
    data class LoadFailed(val cause: LoadFailureCause) : LocalError
    data object ContextLimitExceeded : LocalError
    data class GenerationFailed(val message: String) : LocalError
}

enum class LoadFailureCause { CORRUPTED, INCOMPATIBLE, OUT_OF_MEMORY, TIMEOUT }
