package br.com.ademar.kasko.data.local.mediapipe

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalRequest
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.util.Collections

class MediaPipeLocalLlmDataSourceTest {

    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private inner class FakeLlmEngine(val id: Int) : LlmEngine {
        val prompts = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null

        @Volatile var closed = false

        override fun sizeInTokens(text: String): Int = text.length

        override suspend fun generate(prompt: String): String {
            check(!closed) { "generate on closed engine" }
            events += "generate#$id"
            prompts += prompt
            gate?.await()
            check(!closed) { "engine closed during inference" }
            return "resposta#$id"
        }

        override fun close() {
            events += "close#$id"
            closed = true
        }
    }

    private inner class FakeLlmEngineFactory : LlmEngineFactory {
        val created = mutableListOf<FakeLlmEngine>()
        var failure: (() -> Throwable)? = null
        var onCreate: (FakeLlmEngine) -> Unit = {}

        override fun create(modelPath: String, maxTokens: Int): LlmEngine {
            events += "create"
            failure?.let { throw it() }
            return FakeLlmEngine(created.size + 1).also {
                created += it
                onCreate(it)
            }
        }
    }

    private class FakeModelManager(var path: String? = "/models/gemma.task") : ModelManager {
        override val models: Flow<List<LocalModelInfo>> = emptyFlow()
        override val activeModel: Flow<LocalModelInfo?> = emptyFlow()
        override suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck = error("unused")
        override fun import(source: SelectedFile): Flow<ImportProgress> = error("unused")
        override suspend fun setActive(id: String) = error("unused")
        override suspend fun delete(id: String) = error("unused")
        override fun activeModelPath(): String? = path
    }

    private class TestDispatchers(main: CoroutineDispatcher, loader: CoroutineDispatcher = main) : DispatcherProvider {
        override val io = main
        override val default = main
        override val main = main
        override val localInference = loader
    }

    private val factory = FakeLlmEngineFactory()
    private val modelManager = FakeModelManager()

    private fun TestScope.source(
        config: LocalModelConfig = LocalModelConfig(maxTokens = 1000, reservedForOutput = 100),
        loader: CoroutineDispatcher? = null,
    ): MediaPipeLocalLlmDataSource {
        val main = StandardTestDispatcher(testScheduler)
        return MediaPipeLocalLlmDataSource(factory, modelManager, TestDispatchers(main, loader ?: main), config)
    }

    private fun request(text: String, history: List<ChatMessage> = emptyList(), persona: String = "Persona") =
        LocalRequest(systemInstruction = persona, history = history, userMessage = text)

    private fun msg(id: Long, role: Role, text: String) =
        ChatMessage(id = id, role = role, text = text, timestampMillis = id, mode = AssistantMode.OFFLINE_EDGE)

    @Test
    fun `does not load until the first request`() = runTest {
        val source = source()
        advanceUntilIdle()
        assertTrue(factory.created.isEmpty())
        assertFalse(source.isLoading.value)

        assertEquals(LocalResult.Ok(Unit), source.ensureLoaded())
        assertEquals(1, factory.created.size)
    }

    @Test
    fun `no active model reports NoActiveModel without loading`() = runTest {
        modelManager.path = null
        val source = source()

        assertFalse(source.isAvailable())
        assertEquals(LocalResult.Err(LocalError.NoActiveModel), source.generate(request("oi")))
        assertTrue(events.isEmpty())
    }

    @Test
    fun `concurrent requests share a single load and run in arrival order`() = runTest {
        val source = source()
        val replies = (1..3).map { i -> async { source.generate(request("pedido $i")) } }
        advanceUntilIdle()

        assertEquals(1, factory.created.size)
        replies.forEach { assertEquals(LocalResult.Ok("resposta#1"), it.await()) }
        val engine = factory.created.single()
        assertEquals(listOf("pedido 1", "pedido 2", "pedido 3"), engine.prompts.map { it.lines()[2].removePrefix("Usuário: ") })
    }

    @Test
    fun `load failure is reported to all waiting requests and retried on the next one`() = runTest {
        val source = source()
        factory.failure = { IllegalArgumentException("unsupported model format") }
        val first = async { source.generate(request("a")) }
        val second = async { source.generate(request("b")) }
        advanceUntilIdle()

        val failed = LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.INCOMPATIBLE))
        assertEquals(failed, first.await())
        assertEquals(failed, second.await())
        assertEquals(1, events.count { it == "create" })
        assertFalse(source.isLoading.value)

        factory.failure = null
        assertEquals(LocalResult.Ok("resposta#1"), source.generate(request("c")))
        assertEquals(2, events.count { it == "create" })
    }

    @Test
    fun `out of memory and corrupted file are classified`() = runTest {
        val source = source()
        factory.failure = { OutOfMemoryError("Failed to allocate") }
        assertEquals(LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.OUT_OF_MEMORY)), source.ensureLoaded())

        factory.failure = { RuntimeException("wrapped", FileNotFoundException("/models/gemma.task")) }
        assertEquals(LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.CORRUPTED)), source.ensureLoaded())

        factory.failure = { IllegalStateException("Model file is corrupted") }
        assertEquals(LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.CORRUPTED)), source.ensureLoaded())
        assertFalse(source.isLoading.value)
    }

    @Test
    fun `out of memory on load leaves the source usable and the next request loads again`() = runTest {
        val source = source()
        factory.failure = { OutOfMemoryError("Failed to allocate") }
        assertEquals(
            LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.OUT_OF_MEMORY)),
            source.generate(request("a")),
        )
        assertTrue(factory.created.isEmpty())

        factory.failure = null
        assertEquals(LocalResult.Ok("resposta#1"), source.generate(request("b")))
        assertEquals(2, events.count { it == "create" })
    }

    @Test
    fun `load exceeding 30 seconds times out, closes the late engine and retries next time`() = runTest {
        // Dispatcher de carga com agendador próprio, nunca avançado sozinho: simula a carga travada.
        val loaderScheduler = TestCoroutineScheduler()
        val source = source(
            config = LocalModelConfig(maxTokens = 1000, reservedForOutput = 100),
            loader = StandardTestDispatcher(loaderScheduler),
        )

        val pending = async { source.ensureLoaded() }
        runCurrent()
        assertTrue(source.isLoading.value)

        advanceUntilIdle()
        assertEquals(LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.TIMEOUT)), pending.await())
        assertEquals(30_000L, currentTime)
        assertFalse(source.isLoading.value)

        // A carga abandonada termina depois e é fechada imediatamente.
        loaderScheduler.runCurrent()
        assertTrue(factory.created.single().closed)

        val retry = async { source.ensureLoaded() }
        runCurrent()
        loaderScheduler.runCurrent()
        advanceUntilIdle()
        assertEquals(LocalResult.Ok(Unit), retry.await())
        assertEquals(2, factory.created.size)
        assertFalse(factory.created[1].closed)
    }

    @Test
    fun `trim memory during inference defers unload until it ends and before the next inference`() = runTest {
        val source = source()
        factory.onCreate = { if (it.id == 1) it.gate = CompletableDeferred() }

        val first = async { source.generate(request("a")) }
        runCurrent()
        source.onTrimMemory(15)
        val second = async { source.generate(request("b")) }
        runCurrent()
        val engine1 = factory.created.single()
        assertFalse(engine1.closed)

        engine1.gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(LocalResult.Ok("resposta#1"), first.await())
        assertEquals(LocalResult.Ok("resposta#2"), second.await())
        assertEquals(listOf("create", "generate#1", "close#1", "create", "generate#2"), events)
    }

    @Test
    fun `trim memory levels follow the policy when idle`() = runTest {
        val source = source()
        source.ensureLoaded()

        source.onTrimMemory(5)
        advanceUntilIdle()
        assertFalse(factory.created.single().closed)

        source.onTrimMemory(10)
        advanceUntilIdle()
        assertTrue(factory.created.single().closed)

        source.ensureLoaded()
        source.onTrimMemory(20)
        advanceUntilIdle()
        assertTrue(factory.created[1].closed)
    }

    @Test
    fun `unload closes the engine and the next request reloads`() = runTest {
        val source = source()
        source.ensureLoaded()

        source.unload()
        assertTrue(factory.created.single().closed)

        assertEquals(LocalResult.Ok("resposta#2"), source.generate(request("oi")))
        assertEquals(2, factory.created.size)
    }

    @Test
    fun `persona plus message over the limit returns ContextLimitExceeded without inference`() = runTest {
        val source = source(config = LocalModelConfig(maxTokens = 50, reservedForOutput = 10))

        val result = source.generate(request("oi", persona = "P".repeat(40)))

        assertEquals(LocalResult.Err(LocalError.ContextLimitExceeded), result)
        assertTrue(factory.created.single().prompts.isEmpty())
    }

    @Test
    fun `prompt uses turn format, drops oldest history and the duplicated current turn`() = runTest {
        // Contagem por caracteres: persona 7 + "Usuário: tudo bem?" 18 = 25; orçamento 60 - 10 = 50.
        val source = source(config = LocalModelConfig(maxTokens = 60, reservedForOutput = 10))
        val history = listOf(
            msg(1, Role.USER, "mensagem antiga"), // 24, não cabe
            msg(2, Role.USER, "oi"), // 11
            msg(3, Role.ASSISTANT, "olá!"), // 10
            msg(4, Role.USER, "tudo bem?"), // turno atual já persistido
        )

        source.generate(request("tudo bem?", history = history))

        assertEquals(
            "Persona\n\nUsuário: oi\nKasko: olá!\nUsuário: tudo bem?\nKasko:",
            factory.created.single().prompts.single(),
        )
    }
}
