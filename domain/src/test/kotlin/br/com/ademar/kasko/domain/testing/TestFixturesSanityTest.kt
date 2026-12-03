package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.MarkdownDetector
import br.com.ademar.kasko.domain.logic.PhoneNumberNormalizer
import br.com.ademar.kasko.domain.logic.ValidationResult
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import br.com.ademar.kasko.domain.repository.ConversationMemory
import br.com.ademar.kasko.domain.testing.arb.arbChatHistory
import br.com.ademar.kasko.domain.testing.arb.arbInvalidDeviceAction
import br.com.ademar.kasko.domain.testing.arb.arbMarkdownFreeText
import br.com.ademar.kasko.domain.testing.arb.arbMarkdownText
import br.com.ademar.kasko.domain.testing.arb.arbPhoneSample
import br.com.ademar.kasko.domain.testing.arb.arbValidDeviceAction
import io.kotest.common.ExperimentalKotest
import io.kotest.property.PropTestConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import io.kotest.property.checkAll
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalKotest::class)
class TestFixturesSanityTest {

    private val config = PropTestConfig(iterations = 200)
    private fun request() = CloudRequest("k", "persona", emptyList(), TestToolDefinitions.all)

    @Test
    fun `nuvem simulada segue a fila, registra pedidos e respeita o tempo virtual`() = runTest {
        val cloud = FakeCloudLlmDataSource()
        cloud.enqueue(CloudResult.Failure(FallbackCause.HTTP_503))
        cloud.enqueue(CloudResult.Success("tarde"), delayMillis = 6_000)

        assertEquals(CloudResult.Failure(FallbackCause.HTTP_503), cloud.generate(request()))
        assertNull(withTimeoutOrNull(5_000) { cloud.generate(request()) })
        assertEquals(CloudResult.Success(FakeCloudLlmDataSource.DEFAULT_TEXT), cloud.generate(request()))

        assertEquals(3, cloud.generateCallCount)
        assertEquals(1, cloud.cancelledCount)
        assertEquals(2, cloud.completedCount)
        assertEquals(5_000, testScheduler.currentTime)
    }

    @Test
    fun `conectividade conta consultas e invalida rede NONE`() {
        val net = FakeConnectivityMonitor()
        assertEquals(0, net.queryCount)
        assertTrue(net.isValidatedInternet.value)
        net.setStatus(NetworkType.NONE, validated = true)
        assertFalse(net.currentStatus().validated)
        assertEquals(2, net.queryCount)
    }

    @Test
    fun `memoria guarda as 10 mais recentes em ordem e atribui ids`() = runTest {
        val memory = InMemoryConversationMemory()
        repeat(13) {
            memory.append(ChatMessage(role = Role.USER, text = "m$it", timestampMillis = it.toLong(), mode = AssistantMode.ONLINE_CLOUD))
        }
        val snap = memory.snapshot()
        assertEquals(ConversationMemory.CAPACITY, snap.size)
        assertEquals((3 until 13).map { "m$it" }, snap.map { it.text })
        assertTrue(snap.all { it.id != 0L })
    }

    @Test
    fun `api key simulada valida, mantem chave em falha e apaga quando corrompida`() = runTest {
        val store = FakeApiKeyStore()
        assertInstanceOf(ApiKeySaveResult.Saved::class.java, store.save("  AIzaChave123  "))
        assertEquals(ApiKeySaveResult.Empty, store.save("   "))
        store.failSaves = true
        assertEquals(ApiKeySaveResult.StorageFailed, store.save("outra"))
        assertEquals(ApiKeyReadResult.Present("AIzaChave123"), store.read())
        store.corrupt()
        assertEquals(ApiKeyReadResult.Corrupted, store.read())
        assertEquals(ApiKeyReadResult.None, store.read())
    }

    @Test
    fun `confirmacao expira em 10 s de tempo virtual ou aceita resposta`() = runTest {
        val gateway = FakeConfirmationGateway(autoOutcome = null)
        val target = CallTarget("Maria", "5511987654321")

        val timedOut = async { gateway.requestCallConfirmation(target) }
        runCurrent()
        assertEquals(target, gateway.pending.value?.target)
        advanceTimeBy(10_001)
        assertEquals(ConfirmationOutcome.TIMEOUT, timedOut.await())
        assertNull(gateway.pending.value)

        val answered = async { gateway.requestCallConfirmation(target) }
        runCurrent()
        gateway.respond(ConfirmationOutcome.DECLINED)
        assertEquals(ConfirmationOutcome.DECLINED, answered.await())
    }

    @Test
    fun `relogio virtual acompanha o scheduler`() = runTest {
        val clock = FakeClock.virtual(testScheduler)
        advanceTimeBy(1_234)
        assertEquals(1_234, clock.monotonicMillis())
        assertEquals(FakeClock.DEFAULT_EPOCH_MILLIS + 1_234, clock.nowMillis())
    }

    @Test
    fun `executor simulado registra origem e nao depende dela`() = runTest {
        val executor = FakeDeviceActionExecutor()
        checkAll(config, arbValidDeviceAction()) { action ->
            assertEquals(executor.execute(action, ActionOrigin.CLOUD), executor.execute(action, ActionOrigin.OFFLINE_PARSER))
        }
        assertEquals(400, executor.executeCallCount)
        assertEquals(12, executor.supportedTools.size)
    }

    @Test
    fun `geradores de DeviceAction respeitam o validador`() = runTest {
        checkAll(config, arbValidDeviceAction()) { assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(it)) }
        checkAll(config, arbInvalidDeviceAction()) { assertInstanceOf(ValidationResult.Invalid::class.java, DeviceActionValidator.validate(it)) }
    }

    @Test
    fun `geradores de texto respeitam o detector de Markdown`() = runTest {
        checkAll(config, arbMarkdownFreeText()) { assertFalse(MarkdownDetector.containsMarkdown(it), it) }
        checkAll(config, arbMarkdownText()) { assertTrue(MarkdownDetector.containsMarkdown(it), it) }
    }

    @Test
    fun `numeros gerados normalizam para o valor esperado`() = runTest {
        checkAll(config, arbPhoneSample()) {
            assertEquals(it.expectedDigits, PhoneNumberNormalizer.toWhatsAppNumber(it.raw, "55"), it.raw)
        }
    }

    @Test
    fun `historico gerado esta em ordem cronologica`() = runTest {
        checkAll(config, arbChatHistory()) { history ->
            assertEquals(history.sortedBy { it.timestampMillis }, history)
        }
    }
}
