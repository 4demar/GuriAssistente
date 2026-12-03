package br.com.ademar.kasko.data.repository

import br.com.ademar.kasko.domain.logic.MarkdownResponseSanitizer
import br.com.ademar.kasko.domain.logic.PersonaPrompt
import br.com.ademar.kasko.domain.logic.RegexOfflineIntentParser
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import br.com.ademar.kasko.domain.testing.FakeClock
import br.com.ademar.kasko.domain.testing.FakeCloudLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeConnectivityMonitor
import br.com.ademar.kasko.domain.testing.FakeDeviceActionExecutor
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.testing.InMemoryConversationMemory
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Testes de fumaça do roteamento; a suíte completa fica na tarefa 14.3. */
class HybridAssistantRepositoryImplSmokeTest {

    private val cloud = FakeCloudLlmDataSource()
    private val local = FakeLocalLlmDataSource()
    private val connectivity = FakeConnectivityMonitor()
    private val memory = InMemoryConversationMemory()
    private val settings = FakeSettingsRepository(SettingsSnapshot(privacyConsentAccepted = true))
    private val keys = FakeApiKeyStore("chave-de-teste")
    private val executor = FakeDeviceActionExecutor()

    private fun TestScope.repo() = HybridAssistantRepositoryImpl(
        cloud, local, connectivity, memory, settings, keys, RegexOfflineIntentParser(), executor,
        MarkdownResponseSanitizer(), FakeClock.virtual(testScheduler), cloudTimeoutMillis = 5_000,
    )

    @Test
    fun `nuvem com sucesso sanitiza e persiste com ONLINE_CLOUD`() = runTest {
        cloud.enqueue(CloudResult.Success("**Bah**, tudo certo."))
        val reply = repo().send("oi") as AssistantReply.Text

        assertEquals("Bah, tudo certo.", reply.spokenText)
        assertEquals(AssistantMode.ONLINE_CLOUD, reply.mode)
        assertEquals(PersonaPrompt.BASE, cloud.requests.single().systemInstruction)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), memory.current.map { it.role })
        assertEquals(AssistantMode.ONLINE_CLOUD, memory.current.last().mode)
    }

    @Test
    fun `timeout cai no local com Fallback_Notice so na primeira resposta`() = runTest {
        cloud.enqueue(CloudResult.Success("tardia"), delayMillis = 6_000)
        cloud.enqueue(CloudResult.Failure(br.com.ademar.kasko.domain.model.FallbackCause.HTTP_503))
        val repo = repo()

        val first = repo.send("conta uma piada") as AssistantReply.Text
        val second = repo.send("outra") as AssistantReply.Text

        assertTrue(first.spokenText.startsWith(HybridAssistantRepositoryImpl.FALLBACK_NOTICE_TEXT))
        assertTrue(ReplyNotice.FALLBACK_NOTICE_INCLUDED in first.notices)
        assertEquals("Resposta local: outra", second.spokenText)
        assertEquals(AssistantMode.OFFLINE_EDGE, repo.assistantMode.value)
        assertEquals(1, cloud.cancelledCount)
        assertEquals(PersonaPrompt.BASE + PersonaPrompt.OFFLINE_SUFFIX, local.requests.first().systemInstruction)
    }

    @Test
    fun `offline forcado nao consulta rede nem nuvem`() = runTest {
        settings.set(SettingsSnapshot(forcedOffline = true, privacyConsentAccepted = true))
        val reply = repo().send("oi") as AssistantReply.Text

        assertEquals("Resposta local: oi", reply.spokenText)
        assertEquals(0, connectivity.queryCount)
        assertEquals(0, cloud.generateCallCount)
        assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
    }

    @Test
    fun `consentimento recusado usa rota local sem rede e sem aviso de fallback`() = runTest {
        settings.set(SettingsSnapshot(privacyConsentAccepted = false))
        val reply = repo().send("oi") as AssistantReply.Text

        assertEquals(setOf(ReplyNotice.PRIVACY_CONSENT_REQUIRED), reply.notices)
        assertEquals("Resposta local: oi", reply.spokenText)
        assertEquals(0, connectivity.queryCount)
        assertEquals(0, cloud.generateCallCount)
    }

    @Test
    fun `chave ausente vira fallback com atalho`() = runTest {
        keys.setKey(null)
        val reply = repo().send("oi") as AssistantReply.Text

        assertTrue(ReplyNotice.API_KEY_MISSING_SHORTCUT in reply.notices)
        assertTrue(ReplyNotice.FALLBACK_NOTICE_INCLUDED in reply.notices)
        assertEquals(0, cloud.generateCallCount)
    }

    @Test
    fun `parser local executa a acao uma vez sem chamar o modelo`() = runTest {
        connectivity.setOnline(false)
        val reply = repo().send("liga a lanterna") as AssistantReply.Text

        assertEquals(listOf<DeviceAction>(DeviceAction.SetFlashlight(true)), executor.executedActions)
        assertEquals(0, local.generateCallCount)
        assertTrue(reply.spokenText.endsWith("Lanterna ligada."))
    }

    @Test
    fun `sem modelo local responde texto fixo sem persistir`() = runTest {
        connectivity.setOnline(false)
        local.available = false
        val reply = repo().send("oi") as AssistantReply.Text

        assertTrue(reply.spokenText.endsWith(HybridAssistantRepositoryImpl.NO_MODEL_TEXT))
        assertTrue(ReplyNotice.MODEL_MANAGEMENT_SHORTCUT in reply.notices)
        assertEquals(listOf(Role.USER), memory.current.map { it.role })
    }

    @Test
    fun `resposta so com markdown vira Empty e nao persiste`() = runTest {
        cloud.enqueue(CloudResult.Success("  \n "))
        val reply = repo().send("oi")

        assertEquals(AssistantReply.Empty(AssistantMode.ONLINE_CLOUD), reply)
        assertEquals(listOf(Role.USER), memory.current.map { it.role })
    }
}
