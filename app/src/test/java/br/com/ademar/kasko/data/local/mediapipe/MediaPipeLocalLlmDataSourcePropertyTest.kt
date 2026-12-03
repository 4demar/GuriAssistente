package br.com.ademar.kasko.data.local.mediapipe

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.domain.logic.TrimMemoryPolicy
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalRequest
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.Collections
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

class MediaPipeLocalLlmDataSourcePropertyTest {

    /** Motor falso que registra início/fim de inferência e `close()`, e detecta violações. */
    private class Harness {
        val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val violations: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val engines = mutableListOf<Engine>()
        val running = ArrayDeque<CompletableDeferred<Unit>>()

        /** Quando verdadeiro, cada inferência espera um portão liberado pelo teste. */
        var gated = true
        var failure: (() -> Throwable)? = null
        var createCalls = 0

        inner class Engine(val id: Int) : LlmEngine {
            val prompts = mutableListOf<String>()

            @Volatile var inFlight = false

            @Volatile var closed = false

            override fun sizeInTokens(text: String): Int = text.length

            override suspend fun generate(prompt: String): String {
                if (closed) violations += "generate on closed engine #$id"
                if (inFlight) violations += "overlapping inference on engine #$id"
                inFlight = true
                log += "start#$id"
                prompts += prompt
                if (gated) {
                    val gate = CompletableDeferred<Unit>()
                    running.addLast(gate)
                    gate.await()
                }
                if (closed) violations += "engine #$id closed during inference"
                inFlight = false
                log += "end#$id"
                return "resposta:" + userMessageOf(prompt)
            }

            override fun close() {
                if (inFlight) violations += "close() during inference on engine #$id"
                closed = true
                log += "close#$id"
            }
        }

        val factory = object : LlmEngineFactory {
            override fun create(modelPath: String, maxTokens: Int): LlmEngine {
                createCalls++
                failure?.let { throw it() }
                return Engine(engines.size + 1).also {
                    engines += it
                    log += "create#${it.id}"
                }
            }
        }
    }

    private class FakeModelManager(private val path: String? = "/models/gemma.task") : ModelManager {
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

    /** Retém as tarefas despachadas até [release]; depois repassa tudo ao [delegate] (mesmo agendador). */
    private class HeldDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        private val held = mutableListOf<Pair<CoroutineContext, Runnable>>()
        private var released = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val forward = synchronized(this) {
                if (!released) held += context to block
                released
            }
            if (forward) delegate.dispatch(context, block)
        }

        fun release() {
            val pending = synchronized(this) {
                released = true
                held.toList().also { held.clear() }
            }
            pending.forEach { (context, block) -> delegate.dispatch(context, block) }
        }
    }

    private sealed interface Op {
        data object Request : Op
        data class Trim(val level: Int) : Op
        data object FinishInference : Op
        data object RunCurrent : Op
        data class Advance(val millis: Long) : Op
    }

    private val arbLevel = Arb.choice(Arb.element(5, 10, 15, 20, 40, 60, 80), Arb.int(0..80))

    private val arbOp: Arb<Op> = Arb.choice(
        Arb.constant(Op.Request),
        arbLevel.map { Op.Trim(it) },
        Arb.constant(Op.FinishInference),
        Arb.constant(Op.RunCurrent),
        Arb.long(1L..1_000L).map { Op.Advance(it) },
    )

    private enum class LoadOutcome(val failure: (() -> Throwable)?, val cause: LoadFailureCause?) {
        SUCCESS(null, null),
        INCOMPATIBLE({ IllegalArgumentException("unsupported model format") }, LoadFailureCause.INCOMPATIBLE),
        OUT_OF_MEMORY({ OutOfMemoryError("Failed to allocate") }, LoadFailureCause.OUT_OF_MEMORY),
        CORRUPTED({ IOException("truncated file") }, LoadFailureCause.CORRUPTED),
        TIMEOUT(null, LoadFailureCause.TIMEOUT),
    }

    private fun request(text: String) = LocalRequest(systemInstruction = "Persona", history = emptyList(), userMessage = text)

    // Feature: kasko-hybrid-assistant, Property 14: Mapeamento de onTrimMemory
    @Test
    fun property14_trimMemoryMappingAndDeferredUnload(): Unit = runTest(timeout = 120.seconds) {
        checkAll(200, Arb.list(arbOp, 1..30)) { ops ->
            val harness = Harness()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val source = MediaPipeLocalLlmDataSource(
                harness.factory,
                FakeModelManager(),
                TestDispatchers(dispatcher),
                LocalModelConfig(maxTokens = 1000, reservedForOutput = 100),
            )
            val replies = mutableListOf<Deferred<LocalResult<String>>>()

            ops.forEachIndexed { i, op ->
                when (op) {
                    Op.Request -> replies += async { source.generate(request("pedido $i")) }
                    is Op.Trim -> {
                        harness.log += if (TrimMemoryPolicy.shouldUnload(op.level)) "trim+${op.level}" else "trim-${op.level}"
                        source.onTrimMemory(op.level)
                    }
                    Op.FinishInference -> harness.running.removeFirstOrNull()?.complete(Unit)
                    Op.RunCurrent -> runCurrent()
                    is Op.Advance -> advanceTimeBy(op.millis)
                }
            }
            // Drena: libera as inferências restantes até todos os pedidos terminarem.
            for (round in 1..MAX_DRAIN_ROUNDS) {
                advanceUntilIdle()
                if (replies.all { it.isCompleted } && harness.running.isEmpty()) break
                harness.running.removeFirstOrNull()?.complete(Unit)
            }
            advanceUntilIdle()

            val log = harness.log.toList()
            val context = "ops=$ops log=$log"
            assertTrue(harness.violations.isEmpty(), "violations=${harness.violations} $context")
            assertTrue(replies.all { it.isCompleted }, "requests did not finish: $context")
            replies.forEach { reply ->
                val result = reply.await()
                assertTrue(
                    result is LocalResult.Ok || result is LocalResult.Err && result.error is LocalError.GenerationFailed,
                    "unexpected result $result: $context",
                )
            }

            // Sem nível que descarrega, nenhum close().
            if (log.none { it.startsWith("trim+") }) {
                assertTrue(log.none { it.startsWith("close#") }, "close without unloading level: $context")
            }

            // Todo motor vivo quando chega um nível que descarrega é fechado.
            log.forEachIndexed { index, event ->
                if (!event.startsWith("trim+")) return@forEachIndexed
                val before = log.subList(0, index)
                val live = before.filter { it.startsWith("create#") }.map { it.removePrefix("create#") }
                    .filter { id -> "close#$id" !in before }
                live.forEach { id -> assertTrue("close#$id" in log, "engine #$id not closed after $event: $context") }
            }
            assertTrue(harness.engines.count { !it.closed } <= 1, "more than one live engine: $context")

            // Descarregamento pendente: entre o fim da inferência e o close() nenhuma inferência começa.
            log.forEachIndexed { endIndex, event ->
                if (!event.startsWith("end#")) return@forEachIndexed
                val id = event.removePrefix("end#")
                val startIndex = log.subList(0, endIndex).lastIndexOf("start#$id")
                val trimDuring = log.subList(startIndex, endIndex).any { it.startsWith("trim+") }
                if (trimDuring) {
                    val next = log.drop(endIndex + 1).firstOrNull { it.startsWith("start#") || it.startsWith("close#") }
                    assertEquals("close#$id", next, "pending unload not executed first after $event: $context")
                }
            }
        }
    }

    // Feature: kasko-hybrid-assistant, Property 15: Carga única para pedidos concorrentes
    @Test
    fun property15_concurrentRequestsShareSingleLoad(): Unit = runTest(timeout = 120.seconds) {
        checkAll(
            150,
            Arb.int(1..10),
            Arb.element(LoadOutcome.entries),
            Arb.list(Arb.boolean(), 10..10),
        ) { k, outcome, pauses ->
            val harness = Harness().apply {
                gated = false
                failure = outcome.failure
            }
            // O dispatcher de carga retém as tarefas até ser liberado: a carga fica "travada".
            val main = StandardTestDispatcher(testScheduler)
            val loader = HeldDispatcher(main)
            val source = MediaPipeLocalLlmDataSource(
                harness.factory,
                FakeModelManager(),
                TestDispatchers(main, loader),
                LocalModelConfig(maxTokens = 1000, reservedForOutput = 100),
            )

            val replies = (1..k).map { i ->
                async { source.generate(request("pedido $i")) }.also { if (pauses[i - 1]) runCurrent() }
            }
            runCurrent()
            assertTrue(source.isLoading.value, "all requests must arrive during the load")
            assertEquals(0, harness.createCalls)

            if (outcome == LoadOutcome.TIMEOUT) advanceTimeBy(LocalModelConfig.DEFAULT_LOAD_TIMEOUT_MILLIS + 1)
            loader.release()
            advanceUntilIdle()

            val context = "k=$k outcome=$outcome pauses=${pauses.take(k)} log=${harness.log}"
            assertTrue(replies.all { it.isCompleted }, "requests did not finish: $context")
            assertEquals(1, harness.createCalls, context)
            assertFalse(source.isLoading.value, context)
            val results = replies.map { it.await() }
            if (outcome == LoadOutcome.SUCCESS) {
                assertEquals((1..k).map { LocalResult.Ok("resposta:pedido $it") }, results, context)
                assertEquals((1..k).map { "pedido $it" }, harness.engines.single().prompts.map(::userMessageOf), context)
            } else {
                val expected = LocalResult.Err(LocalError.LoadFailed(outcome.cause!!))
                results.forEach { assertEquals(expected, it, context) }
            }
        }
    }

    private companion object {
        const val MAX_DRAIN_ROUNDS = 200

        /** Linha `Usuário: <msg>` imediatamente antes do sufixo `Kasko:` do prompt. */
        fun userMessageOf(prompt: String): String = prompt.lines().dropLast(1).last().removePrefix("Usuário: ")
    }
}
