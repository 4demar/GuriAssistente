package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.logic.TrimMemoryPolicy
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.LocalRequest
import br.com.ademar.kasko.domain.repository.LocalResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Modelo local simulado.
 *
 * - [available] = false faz `ensureLoaded` e `generate` devolverem [LocalError.NoActiveModel].
 * - `ensureLoaded` marca [isLoading] durante [loadDelayMillis] (tempo virtual) e devolve [loadResult].
 * - `generate` consome a fila de [enqueue]; com a fila vazia usa [responder].
 * - `onTrimMemory` descarrega quando [TrimMemoryPolicy.shouldUnload] é verdadeiro.
 */
class FakeLocalLlmDataSource(
    @Volatile var available: Boolean = true,
    @Volatile var loadResult: LocalResult<Unit> = LocalResult.Ok(Unit),
    @Volatile var loadDelayMillis: Long = 0,
    @Volatile var generateDelayMillis: Long = 0,
    @Volatile var responder: (LocalRequest) -> LocalResult<String> = { LocalResult.Ok(defaultReply(it)) },
) : LocalLlmDataSource {

    private val lock = Any()
    private val queued = ArrayDeque<LocalResult<String>>()
    private val _requests = mutableListOf<LocalRequest>()
    private val _trimLevels = mutableListOf<Int>()
    private var _ensureLoadedCalls = 0
    private var _unloadCalls = 0
    private var _isAvailableCalls = 0

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    @Volatile
    var isLoaded: Boolean = false
        private set

    /** Pedidos recebidos por `generate`, em ordem. */
    val requests: List<LocalRequest> get() = synchronized(lock) { _requests.toList() }
    val generateCallCount: Int get() = synchronized(lock) { _requests.size }
    val ensureLoadedCallCount: Int get() = synchronized(lock) { _ensureLoadedCalls }
    val unloadCallCount: Int get() = synchronized(lock) { _unloadCalls }
    val isAvailableCallCount: Int get() = synchronized(lock) { _isAvailableCalls }
    val trimMemoryLevels: List<Int> get() = synchronized(lock) { _trimLevels.toList() }

    fun enqueue(result: LocalResult<String>) = synchronized(lock) { queued.addLast(result) }

    override suspend fun isAvailable(): Boolean {
        synchronized(lock) { _isAvailableCalls++ }
        return available
    }

    override suspend fun ensureLoaded(): LocalResult<Unit> {
        synchronized(lock) { _ensureLoadedCalls++ }
        if (!available) return LocalResult.Err(LocalError.NoActiveModel)
        if (isLoaded) return LocalResult.Ok(Unit)
        _isLoading.value = true
        try {
            if (loadDelayMillis > 0) delay(loadDelayMillis)
        } finally {
            _isLoading.value = false
        }
        val result = loadResult
        if (result is LocalResult.Ok) isLoaded = true
        return result
    }

    override suspend fun generate(request: LocalRequest): LocalResult<String> {
        val next = synchronized(lock) {
            _requests += request
            queued.removeFirstOrNull()
        }
        if (!available) return LocalResult.Err(LocalError.NoActiveModel)
        if (generateDelayMillis > 0) delay(generateDelayMillis)
        return next ?: responder(request)
    }

    override suspend fun unload() {
        synchronized(lock) { _unloadCalls++ }
        isLoaded = false
    }

    override fun onTrimMemory(level: Int) {
        synchronized(lock) { _trimLevels += level }
        if (TrimMemoryPolicy.shouldUnload(level)) isLoaded = false
    }

    companion object {
        fun defaultReply(request: LocalRequest): String = "Resposta local: ${request.userMessage}"
    }
}
