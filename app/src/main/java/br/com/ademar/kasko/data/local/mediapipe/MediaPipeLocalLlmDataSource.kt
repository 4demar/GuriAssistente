package br.com.ademar.kasko.data.local.mediapipe

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.domain.logic.ContextWindow
import br.com.ademar.kasko.domain.logic.ContextWindowBuilder
import br.com.ademar.kasko.domain.logic.TrimMemoryPolicy
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.LocalRequest
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.ModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException

/**
 * Parâmetros do modelo local.
 *
 * - [maxTokens]: janela total (entrada + saída) passada ao MediaPipe (`setMaxTokens`). 2048 cabe
 *   nos modelos pequenos suportados (por exemplo, Gemma 3 1B) sem pressionar a memória do aparelho.
 * - [reservedForOutput]: tokens reservados para a resposta e para os separadores do prompt
 *   (`\n\n`, quebras de linha e o sufixo `Kasko:`), que o [ContextWindowBuilder] não conta.
 * - [loadTimeoutMillis]: tempo limite de carga (7.8).
 */
data class LocalModelConfig(
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val reservedForOutput: Int = DEFAULT_RESERVED_FOR_OUTPUT,
    val loadTimeoutMillis: Long = DEFAULT_LOAD_TIMEOUT_MILLIS,
) {
    companion object {
        const val DEFAULT_MAX_TOKENS = 2048
        const val DEFAULT_RESERVED_FOR_OUTPUT = 512
        const val DEFAULT_LOAD_TIMEOUT_MILLIS = 30_000L
    }
}

/**
 * [LocalLlmDataSource] sobre um [LlmEngine] (MediaPipe em produção).
 *
 * Ciclo de vida (design, "Ciclo de vida do modelo local"):
 * - **Carga preguiçosa e single-flight (7.2, 7.10):** nada é carregado no construtor. O primeiro
 *   pedido cria um [CompletableDeferred] compartilhado; pedidos concorrentes aguardam o mesmo
 *   resultado, e uma falha é reportada a todos eles. O próximo pedido depois de uma falha inicia
 *   uma nova carga (7.8).
 * - **Ordem de chegada (7.10):** a inferência é serializada por um [Mutex] justo (FIFO). Cada
 *   pedido captura o `Deferred` da carga antes de entrar na fila, então todos os pedidos que
 *   chegaram durante uma carga recebem o mesmo resultado, na ordem em que chegaram.
 * - **Tempo limite (7.8):** [LlmEngineFactory.create] é bloqueante e não pode ser interrompido.
 *   Ele roda em `async` no dispatcher dedicado [DispatcherProvider.localInference], e a espera
 *   usa `withTimeout` em [DispatcherProvider.default] (a espera não pode rodar na thread que está
 *   bloqueada pela carga). Ao estourar o tempo, a carga é abandonada e, se terminar depois, a
 *   instância é fechada imediatamente. Uma nova carga fica na fila da mesma thread, depois da
 *   abandonada.
 * - **Descarregamento (7.4, 7.6):** `onTrimMemory` aplica [TrimMemoryPolicy]. Se houver inferência
 *   em curso, o descarregamento fica pendente e é executado ao fim dela, ainda dentro do [Mutex]
 *   de inferência, de modo que nenhuma outra inferência começa antes do `close()`.
 *   [unload] (troca ou exclusão do modelo, 12.10, 12.11) segue a mesma regra e só retorna depois
 *   do `close()`. Uma carga em andamento durante um descarregamento é descartada ao terminar.
 * - **Threads (7.9):** carga, contagem de tokens, geração e `close()` rodam em
 *   [DispatcherProvider.localInference].
 *
 * O estado mutável é protegido por um monitor (`synchronized`) porque [onTrimMemory] não é
 * `suspend` e chega pela thread principal; as seções críticas não suspendem nem bloqueiam.
 */
class MediaPipeLocalLlmDataSource(
    private val engineFactory: LlmEngineFactory,
    private val modelManager: ModelManager,
    private val dispatchers: DispatcherProvider,
    private val config: LocalModelConfig = LocalModelConfig(),
) : LocalLlmDataSource {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    private val inferenceMutex = Mutex()
    private val stateLock = Any()

    // Campos abaixo protegidos por stateLock.
    private var engine: LlmEngine? = null
    private var loading: CompletableDeferred<LocalResult<Unit>>? = null

    /** Incrementado a cada descarregamento; uma carga que termina com outra geração é descartada. */
    private var generation = 0L
    private var inferring = false
    private var unloadPending = false
    private var pendingUnloadDone: CompletableDeferred<Unit>? = null

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    override suspend fun isAvailable(): Boolean = modelManager.activeModelPath() != null

    override suspend fun ensureLoaded(): LocalResult<Unit> = startOrJoinLoad().await()

    override suspend fun generate(request: LocalRequest): LocalResult<String> {
        // Captura (ou inicia) a carga antes de entrar na fila: pedidos que chegam durante a mesma
        // carga compartilham o resultado, inclusive a falha (7.10).
        var load = startOrJoinLoad()
        return inferenceMutex.withLock {
            var acquired: LlmEngine? = null
            for (attempt in 1..MAX_LOAD_ATTEMPTS) {
                val loaded = load.await()
                if (loaded is LocalResult.Err) return@withLock loaded
                acquired = beginInference()
                if (acquired != null) break
                // Descarregado entre a carga e a vez deste pedido: recarrega (7.5).
                load = startOrJoinLoad()
            }
            val current = acquired
                ?: return@withLock LocalResult.Err(LocalError.GenerationFailed(UNLOADED_WHILE_LOADING))
            try {
                runInference(current, request)
            } finally {
                withContext(NonCancellable) { endInference() }
            }
        }
    }

    override suspend fun unload() {
        var toClose: LlmEngine? = null
        val waitFor: CompletableDeferred<Unit>? = synchronized(stateLock) {
            generation++
            if (inferring) {
                unloadPending = true
                pendingUnloadDone ?: CompletableDeferred<Unit>().also { pendingUnloadDone = it }
            } else {
                toClose = engine
                engine = null
                null
            }
        }
        toClose?.let { closeOnEngineThread(it) }
        waitFor?.await()
    }

    override fun onTrimMemory(level: Int) {
        if (!TrimMemoryPolicy.shouldUnload(level)) return
        val toClose = synchronized(stateLock) {
            generation++
            if (inferring) {
                unloadPending = true
                null
            } else {
                engine.also { engine = null }
            }
        } ?: return
        // Chega pela thread principal: o close() nativo roda no dispatcher dedicado, antes de
        // qualquer nova carga enfileirada nele.
        scope.launch(dispatchers.localInference) { closeQuietly(toClose) }
    }

    private fun startOrJoinLoad(): Deferred<LocalResult<Unit>> = synchronized(stateLock) {
        if (engine != null) return LOADED
        loading?.let { return it }
        val path = modelManager.activeModelPath() ?: return NO_ACTIVE_MODEL
        val deferred = CompletableDeferred<LocalResult<Unit>>()
        loading = deferred
        _isLoading.value = true
        val loadGeneration = generation
        scope.launch {
            var result: LocalResult<Unit> = LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.INCOMPATIBLE))
            try {
                result = load(path, loadGeneration)
            } finally {
                synchronized(stateLock) {
                    if (loading === deferred) loading = null
                    _isLoading.value = false
                }
                deferred.complete(result)
            }
        }
        deferred
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun load(path: String, loadGeneration: Long): LocalResult<Unit> {
        val attempt = scope.async(dispatchers.localInference) {
            engineFactory.create(path, config.maxTokens)
        }
        return try {
            val created = withTimeout(config.loadTimeoutMillis) { attempt.await() }
            val stale = synchronized(stateLock) {
                if (generation == loadGeneration) {
                    engine = created
                    false
                } else {
                    true
                }
            }
            // Descarregado durante a carga: a instância não é publicada (7.4, 12.10).
            if (stale) closeOnEngineThread(created)
            LocalResult.Ok(Unit)
        } catch (e: TimeoutCancellationException) {
            // A carga bloqueante não pode ser interrompida: abandona e fecha se ela terminar depois.
            attempt.invokeOnCompletion { cause ->
                if (cause == null) closeQuietly(attempt.getCompleted())
            }
            LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.TIMEOUT))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Inclui OutOfMemoryError: o app continua em execução (7.8). Se o construtor do motor
            // falhou, não há instância parcial a fechar; o MediaPipe libera o que alocou.
            LocalResult.Err(LocalError.LoadFailed(classifyLoadFailure(t)))
        }
    }

    /** Marca a inferência como em curso e devolve o motor, ou `null` se não houver motor carregado. */
    private fun beginInference(): LlmEngine? = synchronized(stateLock) {
        engine?.also { inferring = true }
    }

    /** Fim da inferência: executa o descarregamento pendente antes de liberar a fila (7.6). */
    private suspend fun endInference() {
        var done: CompletableDeferred<Unit>? = null
        val toClose = synchronized(stateLock) {
            inferring = false
            if (unloadPending) {
                unloadPending = false
                done = pendingUnloadDone
                pendingUnloadDone = null
                engine.also { engine = null }
            } else {
                null
            }
        }
        toClose?.let { closeOnEngineThread(it) }
        done?.complete(Unit)
    }

    private suspend fun runInference(engine: LlmEngine, request: LocalRequest): LocalResult<String> =
        withContext(dispatchers.localInference) {
            try {
                val history = historyWithoutCurrentTurn(request.history, request.userMessage)
                val window = ContextWindowBuilder(engine::sizeInTokens).build(
                    persona = request.systemInstruction,
                    history = history,
                    current = request.userMessage,
                    maxTokens = config.maxTokens,
                    reservedForOutput = config.reservedForOutput,
                )
                when (window) {
                    // 7.11: não executa a inferência; a memória da conversa não é tocada aqui.
                    ContextWindow.PersonaAndMessageTooLong -> LocalResult.Err(LocalError.ContextLimitExceeded)
                    is ContextWindow.Fits -> {
                        val prompt = buildPrompt(request.systemInstruction, window.included, request.userMessage)
                        LocalResult.Ok(engine.generate(prompt))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                LocalResult.Err(LocalError.GenerationFailed(t.message ?: t::class.java.simpleName))
            }
        }

    private suspend fun closeOnEngineThread(toClose: LlmEngine) {
        withContext(NonCancellable + dispatchers.localInference) { closeQuietly(toClose) }
    }

    private fun closeQuietly(toClose: LlmEngine) {
        runCatching { toClose.close() }
    }

    internal companion object {
        private const val MAX_LOAD_ATTEMPTS = 3
        private const val UNLOADED_WHILE_LOADING = "local model was unloaded while loading"

        private val LOADED: Deferred<LocalResult<Unit>> = CompletableDeferred(LocalResult.Ok(Unit))
        private val NO_ACTIVE_MODEL: Deferred<LocalResult<Unit>> =
            CompletableDeferred(LocalResult.Err(LocalError.NoActiveModel))

        private val CORRUPTION_HINTS = listOf(
            "corrupt", "no such file", "not found", "failed to open", "unable to open",
            "cannot open", "truncated", "unexpected end", "checksum",
        )

        /**
         * Classifica a falha de carga (7.8, 15.8). Heurística, pois o MediaPipe não expõe códigos
         * de erro estáveis:
         * - [OutOfMemoryError] em qualquer ponto da cadeia de causas → [LoadFailureCause.OUT_OF_MEMORY];
         * - [IOException] (inclui arquivo ausente) na cadeia, ou mensagem que indique arquivo
         *   ausente, truncado ou corrompido → [LoadFailureCause.CORRUPTED];
         * - qualquer outra falha (`IllegalArgumentException`, formato ou arquitetura não suportados,
         *   demais erros do MediaPipe) → [LoadFailureCause.INCOMPATIBLE].
         */
        fun classifyLoadFailure(error: Throwable): LoadFailureCause {
            val chain = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }.take(MAX_CAUSE_DEPTH).toList()
            return when {
                chain.any { it is OutOfMemoryError } -> LoadFailureCause.OUT_OF_MEMORY
                chain.any { it is IOException } -> LoadFailureCause.CORRUPTED
                chain.any { t -> hasCorruptionHint(t.message) } ->
                    LoadFailureCause.CORRUPTED
                else -> LoadFailureCause.INCOMPATIBLE
            }
        }

        private const val MAX_CAUSE_DEPTH = 10

        private fun hasCorruptionHint(message: String?): Boolean {
            val normalized = message.orEmpty().lowercase()
            return CORRUPTION_HINTS.any { hint -> normalized.contains(hint) }
        }

        /**
         * O repositório persiste a mensagem do usuário antes de chamar o modelo; se o histórico
         * terminar com esse mesmo turno, ele é removido para não aparecer duas vezes no prompt.
         */
        fun historyWithoutCurrentTurn(history: List<ChatMessage>, userMessage: String): List<ChatMessage> {
            val last = history.lastOrNull() ?: return history
            return if (last.role == Role.USER && last.text.trim() == userMessage.trim()) history.dropLast(1) else history
        }

        /** Formato de turnos: `<persona>\n\nUsuário: ...\nKasko: ...\nUsuário: <atual>\nKasko:`. */
        fun buildPrompt(persona: String, history: List<ChatMessage>, userMessage: String): String = buildString {
            append(persona)
            append("\n\n")
            history.forEach { message ->
                append(ContextWindowBuilder.formatTurn(message.role, message.text))
                append('\n')
            }
            append(ContextWindowBuilder.formatTurn(Role.USER, userMessage))
            append('\n')
            append(ContextWindowBuilder.ASSISTANT_PREFIX.trimEnd())
        }
    }
}
