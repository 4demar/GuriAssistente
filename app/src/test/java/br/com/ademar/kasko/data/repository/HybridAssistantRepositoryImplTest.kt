package br.com.ademar.kasko.data.repository

import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.CONTEXT_LIMIT_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.FALLBACK_NOTICE_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.GENERATION_FAILED_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.NO_MODEL_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.TOOL_LOOP_LIMIT_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.UNEXPECTED_ERROR_TEXT
import br.com.ademar.kasko.domain.logic.InvalidReason
import br.com.ademar.kasko.domain.logic.MarkdownResponseSanitizer
import br.com.ademar.kasko.domain.logic.OfflineIntentParser
import br.com.ademar.kasko.domain.logic.ParseResult
import br.com.ademar.kasko.domain.logic.RegexOfflineIntentParser
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import br.com.ademar.kasko.domain.testing.FakeClock
import br.com.ademar.kasko.domain.testing.FakeCloudLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeConnectivityMonitor
import br.com.ademar.kasko.domain.testing.FakeDeviceActionExecutor
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.testing.InMemoryConversationMemory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.IOException
import java.time.LocalDateTime
import javax.net.ssl.SSLException

/**
 * Suíte do roteamento híbrido (17.4, 17.6): causas de fallback, chave, SSL, consentimento,
 * falhas do modelo local, limite de chamadas de função e memória. Complementa o smoke test.
 */
class HybridAssistantRepositoryImplTest {

    private val cloud = FakeCloudLlmDataSource()
    private val local = FakeLocalLlmDataSource()
    private val connectivity = FakeConnectivityMonitor()
    private val memory = InMemoryConversationMemory()
    private val settings = FakeSettingsRepository(SettingsSnapshot(privacyConsentAccepted = true))
    private val keys = FakeApiKeyStore("chave-de-teste")
    private val executor = FakeDeviceActionExecutor()

    private fun TestScope.repo(
        cloudSource: CloudLlmDataSource = cloud,
        parser: OfflineIntentParser = RegexOfflineIntentParser(),
    ) = HybridAssistantRepositoryImpl(
        cloudSource, local, connectivity, memory, settings, keys, parser, executor,
        MarkdownResponseSanitizer(), FakeClock.virtual(testScheduler), cloudTimeoutMillis = 5_000,
    )

    private fun roles() = memory.current.map { it.role }

    private suspend fun HybridAssistantRepositoryImpl.text(input: String) = send(input) as AssistantReply.Text

    // ---------- Causas de fallback ----------

    @ParameterizedTest
    @EnumSource(value = FallbackCause::class, names = ["MISSING_KEY"], mode = EnumSource.Mode.EXCLUDE)
    fun `cada causa de fallback cai no local com aviso so na primeira resposta`(cause: FallbackCause) = runTest {
        when (cause) {
            FallbackCause.NO_NETWORK -> connectivity.setOnline(false)
            FallbackCause.TIMEOUT -> cloud.enqueue(CloudResult.Success("tardia"), delayMillis = 6_000)
            else -> cloud.enqueue(CloudResult.Failure(cause))
        }
        cloud.enqueue(CloudResult.Failure(FallbackCause.HTTP_503))
        val repo = repo()

        val first = repo.text("primeira")
        val second = repo.text("segunda")

        val extra = when (cause) {
            FallbackCause.INVALID_KEY -> setOf(ReplyNotice.API_KEY_INVALID_WARNING)
            FallbackCause.SSL -> setOf(ReplyNotice.SECURE_CONNECTION_FAILED)
            else -> emptySet()
        }
        assertEquals("$FALLBACK_NOTICE_TEXT Resposta local: primeira", first.spokenText)
        assertEquals(extra + ReplyNotice.FALLBACK_NOTICE_INCLUDED, first.notices)
        assertEquals(AssistantMode.OFFLINE_EDGE, first.mode)
        assertEquals("Resposta local: segunda", second.spokenText)
        assertFalse(ReplyNotice.FALLBACK_NOTICE_INCLUDED in second.notices)
        assertEquals(AssistantMode.OFFLINE_EDGE, repo.assistantMode.value)
        assertEquals(2, local.generateCallCount)
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.USER, Role.ASSISTANT), roles())
        if (cause == FallbackCause.NO_NETWORK) assertEquals(0, cloud.generateCallCount)
        if (cause == FallbackCause.TIMEOUT) assertFalse(memory.current.any { "tardia" in it.text })
    }

    @Test
    fun `excecao SSL da nuvem vira fallback com aviso de conexao segura`() = runTest {
        val reply = repo(cloudSource = ThrowingCloud(SSLException("handshake"))).text("oi")

        assertEquals(setOf(ReplyNotice.SECURE_CONNECTION_FAILED, ReplyNotice.FALLBACK_NOTICE_INCLUDED), reply.notices)
        assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), roles())
    }

    @Test
    fun `IOException da nuvem vira fallback sem avisos extras`() = runTest {
        val reply = repo(cloudSource = ThrowingCloud(IOException("reset"))).text("oi")

        assertEquals(setOf(ReplyNotice.FALLBACK_NOTICE_INCLUDED), reply.notices)
        assertEquals("$FALLBACK_NOTICE_TEXT Resposta local: oi", reply.spokenText)
        assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
    }

    @Test
    fun `apos fallback um sucesso da nuvem volta ao ONLINE_CLOUD e novo fallback repete o aviso`() = runTest {
        cloud.enqueue(CloudResult.Failure(FallbackCause.HTTP_500))
        cloud.enqueue(CloudResult.Success("Voltei"))
        cloud.enqueue(CloudResult.Failure(FallbackCause.IO))
        val repo = repo()

        val fallback1 = repo.text("um")
        val online = repo.text("dois")
        assertEquals(AssistantMode.ONLINE_CLOUD, repo.assistantMode.value)
        val fallback2 = repo.text("tres")

        assertTrue(ReplyNotice.FALLBACK_NOTICE_INCLUDED in fallback1.notices)
        assertEquals(AssistantReply.Text("Voltei", AssistantMode.ONLINE_CLOUD), online)
        assertTrue(fallback2.spokenText.startsWith(FALLBACK_NOTICE_TEXT))
        assertTrue(ReplyNotice.FALLBACK_NOTICE_INCLUDED in fallback2.notices)
        assertEquals(AssistantMode.OFFLINE_EDGE, repo.assistantMode.value)
    }

    // ---------- API Key ----------

    @Test
    fun `chave corrompida pede novo cadastro sem chamar a nuvem`() = runTest {
        keys.corrupt()
        val reply = repo().text("oi")

        assertEquals(setOf(ReplyNotice.API_KEY_RESET_REQUIRED, ReplyNotice.FALLBACK_NOTICE_INCLUDED), reply.notices)
        assertEquals(0, cloud.generateCallCount)
        assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), roles())
    }

    @Test
    fun `chave so com espacos conta como ausente`() = runTest {
        keys.setKey("   ")
        val reply = repo().text("oi")

        assertTrue(ReplyNotice.API_KEY_MISSING_SHORTCUT in reply.notices)
        assertEquals(0, cloud.generateCallCount)
    }

    // ---------- Consentimento ----------

    @Test
    fun `consentimento recusado nao le a chave e mantem a mensagem do usuario`() = runTest {
        settings.set(SettingsSnapshot(privacyConsentAccepted = false))
        val repo = repo()
        val reply = repo.text("oi")

        assertFalse(reply.spokenText.startsWith(FALLBACK_NOTICE_TEXT))
        assertFalse(ReplyNotice.FALLBACK_NOTICE_INCLUDED in reply.notices)
        assertEquals(AssistantMode.OFFLINE_EDGE, repo.assistantMode.value)
        assertEquals(0, keys.readCallCount)
        assertEquals(0, cloud.generateCallCount)
        assertEquals(0, connectivity.queryCount)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), roles())
    }

    // ---------- Modelo local ----------

    @Test
    fun `NoActiveModel do gerador responde texto fixo com atalho sem persistir`() = runTest {
        connectivity.setOnline(false)
        local.enqueue(LocalResult.Err(LocalError.NoActiveModel))
        val reply = repo().text("oi")

        assertEquals("$FALLBACK_NOTICE_TEXT $NO_MODEL_TEXT", reply.spokenText)
        assertEquals(
            setOf(ReplyNotice.MODEL_MANAGEMENT_SHORTCUT, ReplyNotice.FALLBACK_NOTICE_INCLUDED),
            reply.notices,
        )
        assertEquals(listOf(Role.USER), roles())
    }

    @Test
    fun `sem modelo disponivel nao chama o gerador`() = runTest {
        connectivity.setOnline(false)
        local.available = false
        repo().text("oi")

        assertEquals(0, local.generateCallCount)
        assertEquals(listOf(Role.USER), roles())
    }

    @Test
    fun `falha de carga do modelo inclui aviso de carga e nao persiste`() = runTest {
        connectivity.setOnline(false)
        local.enqueue(LocalResult.Err(LocalError.LoadFailed(LoadFailureCause.OUT_OF_MEMORY)))
        val reply = repo().text("oi")

        assertTrue(reply.spokenText.endsWith(NO_MODEL_TEXT))
        assertTrue(ReplyNotice.MODEL_MANAGEMENT_SHORTCUT in reply.notices)
        assertTrue(ReplyNotice.MODEL_LOAD_FAILED in reply.notices)
        assertEquals(listOf(Role.USER), roles())
    }

    @Test
    fun `falha de geracao responde texto fixo sem persistir e o proximo pedido funciona`() = runTest {
        connectivity.setOnline(false)
        local.enqueue(LocalResult.Err(LocalError.GenerationFailed("parcial")))
        val repo = repo()

        val failed = repo.text("um")
        val next = repo.text("dois")

        assertEquals("$FALLBACK_NOTICE_TEXT $GENERATION_FAILED_TEXT", failed.spokenText)
        assertFalse("parcial" in failed.spokenText)
        assertEquals("Resposta local: dois", next.spokenText)
        assertEquals(listOf(Role.USER, Role.USER, Role.ASSISTANT), roles())
    }

    @Test
    fun `limite de contexto do modelo local responde texto fixo sem persistir`() = runTest {
        connectivity.setOnline(false)
        local.enqueue(LocalResult.Err(LocalError.ContextLimitExceeded))
        val reply = repo().text("oi")

        assertTrue(reply.spokenText.endsWith(CONTEXT_LIMIT_TEXT))
        assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
        assertEquals(listOf(Role.USER), roles())
    }

    // ---------- Chamadas de função ----------

    @Test
    fun `limite de chamadas de funcao responde texto fixo e continua ONLINE_CLOUD`() = runTest {
        cloud.enqueue(CloudResult.ToolLoopLimitExceeded)
        val repo = repo()
        val reply = repo.text("faz tudo")

        assertEquals(
            AssistantReply.Text(TOOL_LOOP_LIMIT_TEXT, AssistantMode.ONLINE_CLOUD, setOf(ReplyNotice.ACTION_NOT_COMPLETED)),
            reply,
        )
        assertEquals(AssistantMode.ONLINE_CLOUD, repo.assistantMode.value)
        assertEquals(0, local.generateCallCount)
        assertEquals(listOf(Role.USER), roles())
    }

    // ---------- Parser offline ----------

    @Test
    fun `parametro invalido do parser responde texto fixo sem executar a acao`() = runTest {
        connectivity.setOnline(false)
        val parser = object : OfflineIntentParser {
            override fun parse(text: String, now: LocalDateTime): ParseResult =
                ParseResult.InvalidParameter("set_volume", "level", InvalidReason.OUT_OF_RANGE)
        }
        val reply = repo(parser = parser).text("volume no 200")

        val expected = ResultDescriptions.failure(FailureReason.INVALID_PARAMETER, "level")
        assertEquals("$FALLBACK_NOTICE_TEXT $expected", reply.spokenText)
        assertEquals(0, executor.executeCallCount)
        assertEquals(0, local.generateCallCount)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), roles())
    }

    // ---------- Entrada e robustez ----------

    @Test
    fun `entrada em branco devolve Empty sem persistir nem consultar nada`() = runTest {
        val reply = repo().send("   \n ")

        assertEquals(AssistantReply.Empty(AssistantMode.ONLINE_CLOUD), reply)
        assertEquals(0, memory.appendCallCount)
        assertEquals(0, cloud.generateCallCount)
        assertEquals(0, local.generateCallCount)
        assertEquals(0, keys.readCallCount)
        assertEquals(0, connectivity.queryCount)
    }

    @Test
    fun `excecao inesperada de dependencia vira texto fixo e mantem a mensagem do usuario`() = runTest {
        connectivity.setOnline(false)
        local.responder = { throw IllegalStateException("boom") }
        val repo = repo()

        val reply = repo.text("oi")

        assertEquals(UNEXPECTED_ERROR_TEXT, reply.spokenText)
        assertEquals(listOf(Role.USER), roles())

        local.responder = { LocalResult.Ok(FakeLocalLlmDataSource.defaultReply(it)) }
        assertTrue(repo.text("de novo").spokenText.endsWith("Resposta local: de novo"))
    }

    @Test
    fun `CancellationException propaga para quem chamou`() = runTest {
        connectivity.setOnline(false)
        local.responder = { throw CancellationException("cancelado") }

        val thrown = runCatching { repo().send("oi") }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
    }

    @Test
    fun `pedidos concorrentes sao serializados`() = runTest {
        cloud.enqueue(CloudResult.Success("primeira"), delayMillis = 1_000)
        cloud.enqueue(CloudResult.Success("segunda"))
        val repo = repo()

        val a = async { repo.send("um") }
        val b = async { repo.send("dois") }
        a.await()
        b.await()

        assertEquals(
            listOf(Role.USER to "um", Role.ASSISTANT to "primeira", Role.USER to "dois"),
            cloud.requests[1].history.map { it.role to it.text },
        )
        assertEquals(listOf("um", "primeira", "dois", "segunda"), memory.current.map { it.text })
    }

    /** Nuvem que lança [error] em `generate`. */
    private class ThrowingCloud(private val error: Exception) : CloudLlmDataSource {
        override suspend fun generate(request: CloudRequest): CloudResult = throw error
        override suspend fun testConnection(apiKey: String): ConnectionTestResult = ConnectionTestResult.SUCCESS
    }
}
