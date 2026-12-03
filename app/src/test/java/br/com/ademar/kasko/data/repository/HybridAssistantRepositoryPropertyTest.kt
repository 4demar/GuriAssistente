package br.com.ademar.kasko.data.repository

import app.cash.turbine.Event
import app.cash.turbine.test
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.CONTEXT_LIMIT_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.FALLBACK_NOTICE_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.GENERATION_FAILED_TEXT
import br.com.ademar.kasko.data.repository.HybridAssistantRepositoryImpl.Companion.NO_MODEL_TEXT
import br.com.ademar.kasko.domain.logic.MarkdownResponseSanitizer
import br.com.ademar.kasko.domain.logic.ParseResult
import br.com.ademar.kasko.domain.logic.PersonaPrompt
import br.com.ademar.kasko.domain.logic.RegexOfflineIntentParser
import br.com.ademar.kasko.domain.logic.ResponseSanitizer
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.testing.CloudStep
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import br.com.ademar.kasko.domain.testing.FakeClock
import br.com.ademar.kasko.domain.testing.FakeCloudLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeConnectivityMonitor
import br.com.ademar.kasko.domain.testing.FakeDeviceActionExecutor
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.testing.InMemoryConversationMemory
import br.com.ademar.kasko.domain.testing.TestToolDefinitions
import br.com.ademar.kasko.domain.testing.arb.CLOUD_TIMEOUT_MILLIS
import br.com.ademar.kasko.domain.testing.arb.arbChatHistory
import br.com.ademar.kasko.domain.testing.arb.arbChatText
import br.com.ademar.kasko.domain.testing.arb.arbCloudResult
import br.com.ademar.kasko.domain.testing.arb.arbCloudStep
import br.com.ademar.kasko.domain.testing.arb.arbCloudSteps
import br.com.ademar.kasko.domain.testing.arb.arbMarkdownFreeText
import br.com.ademar.kasko.domain.testing.arb.arbPlainSentence
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes

/**
 * Propriedades do roteamento híbrido (tarefas 14.4 a 14.12): Properties 1, 4, 6, 7, 8, 9, 10, 18 e 23
 * do design. Cada iteração monta um repositório e fakes novos sobre o tempo virtual do `runTest`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HybridAssistantRepositoryPropertyTest {

    // ---------- Property 1 ----------

    // Feature: kasko-hybrid-assistant, Property 1: Persona idêntica com sufixo offline apenas acrescentado
    @Test
    fun `persona da nuvem e BASE e a do modelo local e BASE mais o sufixo offline`(): Unit = runTest(timeout = TIMEOUT) {
        val turn = arbitrary {
            P1Turn(arbChatText().bind(), arbCloudStep().bind(), Arb.boolean().bind(), Arb.boolean().bind())
        }
        checkAll(ITERATIONS, Arb.list(turn, 1..8)) { turns ->
            val h = Harness(testScheduler)
            for (t in turns) {
                h.settings.set(h.settings.current.copy(forcedOffline = t.forced))
                h.connectivity.setOnline(t.online)
                if (h.cloudWillBeCalled()) h.cloud.enqueue(t.step)
                h.repo.send(t.text)
            }

            h.cloud.requests.forEach { assertEquals(PersonaPrompt.BASE, it.systemInstruction) }
            h.local.requests.forEach {
                assertEquals(PersonaPrompt.BASE + PersonaPrompt.OFFLINE_SUFFIX, it.systemInstruction)
                assertTrue(it.systemInstruction.startsWith(PersonaPrompt.BASE))
            }
        }
    }

    // ---------- Property 4 ----------

    // Feature: kasko-hybrid-assistant, Property 4: Respostas vazias, com erro ou canceladas não são faladas nem persistidas
    @Test
    fun `respostas vazias com erro ou canceladas nao sao faladas nem persistidas`(): Unit = runTest(timeout = TIMEOUT) {
        // Texto sem intenção: o turno sempre chega ao modelo (nuvem ou local).
        checkAll(ITERATIONS, arbChatHistory(0..9), arbBadOutcome(), arbNoIntentSentence()) { history, bad, text ->
            val h = Harness(testScheduler, initialMemory = history)
            val assistantBefore = h.memory.current.filter { it.role == Role.ASSISTANT }

            when (bad) {
                is BadOutcome.CloudMarkdownOnly -> {
                    h.cloud.enqueue(CloudResult.Success(bad.markdown))
                    assertTrue(h.repo.send(text) is AssistantReply.Empty)
                }
                is BadOutcome.LocalMarkdownOnly -> {
                    h.connectivity.setOnline(false)
                    h.local.enqueue(LocalResult.Ok(bad.markdown))
                    assertTrue(h.repo.send(text) is AssistantReply.Empty)
                    assertEquals(1, h.local.generateCallCount)
                }
                is BadOutcome.LocalFailure -> {
                    h.connectivity.setOnline(false)
                    h.local.enqueue(LocalResult.Err(bad.error))
                    val reply = h.repo.send(text) as AssistantReply.Text
                    val spoken = reply.spokenText.removePrefix("$FALLBACK_NOTICE_TEXT ")
                    assertTrue(spoken in FIXED_ERROR_TEXTS, "texto não fixo: $spoken")
                    assertEquals(1, h.local.generateCallCount)
                }
                is BadOutcome.CancelledCloud -> {
                    h.cloud.enqueue(CloudResult.Success("Resposta da nuvem cancelada"), delayMillis = bad.delayMillis)
                    val job = launch { h.repo.send(text) }
                    testScheduler.runCurrent()
                    job.cancel()
                    job.join()
                    assertTrue(job.isCancelled)
                }
                is BadOutcome.CancelledLocal -> {
                    h.connectivity.setOnline(false)
                    h.local.generateDelayMillis = bad.delayMillis
                    val job = launch { h.repo.send(text) }
                    testScheduler.runCurrent()
                    job.cancel()
                    job.join()
                    assertTrue(job.isCancelled)
                }
            }

            // O repositório não fala; o TtsEngine só recebe `speak` para AssistantReply.Text com texto do modelo.
            assertTrue(h.memory.appended.none { it.role == Role.ASSISTANT })
            assertEquals(assistantBefore, h.memory.current.filter { it.role == Role.ASSISTANT })
        }
    }

    // ---------- Property 6 ----------

    // Feature: kasko-hybrid-assistant, Property 6: Uma resposta por pedido e Fallback_Notice só no início de cada período de fallback
    @Test
    fun `uma resposta por pedido e Fallback_Notice so na primeira resposta de cada periodo de fallback`(): Unit =
        runTest(timeout = TIMEOUT) {
            checkAll(ITERATIONS, Arb.list(arbTurn(), 1..12)) { turns ->
                val h = Harness(testScheduler)
                var mode = AssistantMode.ONLINE_CLOUD

                turns.forEachIndexed { i, turn ->
                    h.arrange(turn)
                    val reply = h.repo.send(turn.text)

                    val expectNotice = turn.outcome != Outcome.SUCCESS && mode == AssistantMode.ONLINE_CLOUD
                    mode = if (turn.outcome == Outcome.SUCCESS) AssistantMode.ONLINE_CLOUD else AssistantMode.OFFLINE_EDGE
                    if (turn.outcome != Outcome.SUCCESS) assertTrue(reply is AssistantReply.Text, "pedido $i")
                    assertEquals(expectNotice, reply.hasNoticeFlag(), "pedido $i: $turns")
                    assertEquals(expectNotice, reply.startsWithNotice(), "pedido $i: $turns")
                    assertEquals(mode, reply.mode, "pedido $i")
                }
            }
        }

    // ---------- Property 7 ----------

    // Feature: kasko-hybrid-assistant, Property 7: Recuperação para ONLINE_CLOUD em sucesso da nuvem
    @Test
    fun `sucesso da nuvem apos periodo offline volta a ONLINE_CLOUD antes da entrega e sem aviso`(): Unit =
        runTest(timeout = TIMEOUT) {
            checkAll(
                ITERATIONS,
                Arb.list(arbEvent(), 0..8),
                arbGoOffline(),
                arbMarkdownFreeText(),
                Arb.long(0L until CLOUD_TIMEOUT_MILLIS),
            ) { prefix, goOffline, cloudText, delay ->
                val h = Harness(testScheduler)
                prefix.forEach { h.apply(it) }
                h.apply(RoutingEvent.SetForced(false))
                h.apply(RoutingEvent.SetConsent(true))
                goOffline.forEach { h.apply(it) }
                assertEquals(AssistantMode.OFFLINE_EDGE, h.repo.assistantMode.value, "pré-condição: $prefix $goOffline")
                assertFalse(h.settings.current.forcedOffline)

                h.cloud.reset()
                h.connectivity.setOnline(true)
                h.keys.setKey(KEY)
                h.cloud.enqueue(CloudResult.Success(cloudText), delayMillis = delay)
                h.sanitizer.modesAtSanitize.clear()
                val reply = h.repo.send("e agora?") as AssistantReply.Text

                // O sanitizador roda dentro da entrega: o modo já era ONLINE_CLOUD nesse momento.
                assertEquals(listOf(AssistantMode.ONLINE_CLOUD), h.sanitizer.modesAtSanitize)
                assertEquals(AssistantMode.ONLINE_CLOUD, reply.mode)
                assertEquals(AssistantMode.ONLINE_CLOUD, h.repo.assistantMode.value)
                assertFalse(reply.hasNoticeFlag())
                assertFalse(reply.startsWithNotice())
            }
        }

    // ---------- Property 8 ----------

    // Feature: kasko-hybrid-assistant, Property 8: Offline forçado nunca consulta rede nem nuvem
    @Test
    fun `offline forcado nunca consulta rede nem nuvem e nunca da aviso`(): Unit = runTest(timeout = TIMEOUT) {
        val turn = arbitrary {
            P8Turn(
                text = arbChatText().bind(),
                step = arbCloudStep().bind(),
                network = Arb.enum<NetworkType>().bind(),
                key = Arb.element(KeyState.entries).bind(),
                consent = Arb.boolean().bind(),
            )
        }
        checkAll(ITERATIONS, Arb.list(turn, 1..8)) { turns ->
            val h = Harness(testScheduler, settings = SettingsSnapshot(forcedOffline = true, privacyConsentAccepted = true))
            h.repo.onForcedOfflineChanged(true)
            assertEquals(AssistantMode.OFFLINE_EDGE, h.repo.assistantMode.value)

            for (t in turns) {
                h.settings.set(h.settings.current.copy(privacyConsentAccepted = t.consent))
                h.connectivity.setStatus(t.network)
                when (t.key) {
                    KeyState.PRESENT -> h.keys.setKey(KEY)
                    KeyState.ABSENT -> h.keys.setKey(null)
                    KeyState.CORRUPTED -> h.keys.corrupt()
                }
                h.cloud.enqueue(t.step)

                val reply = h.repo.send(t.text)

                assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
                assertEquals(AssistantMode.OFFLINE_EDGE, h.repo.assistantMode.value)
                assertFalse(reply.hasNoticeFlag())
                assertFalse(reply.startsWithNotice())
            }
            assertEquals(0, h.connectivity.queryCount)
            assertEquals(0, h.cloud.generateCallCount)
        }
    }

    // ---------- Property 9 ----------

    // Feature: kasko-hybrid-assistant, Property 9: Fluxo de modo emite só em mudança
    @Test
    fun `fluxo de modo nunca emite dois valores iguais seguidos`(): Unit = runTest(timeout = TIMEOUT) {
        checkAll(ITERATIONS, Arb.list(arbEvent(), 1..15)) { events ->
            val h = Harness(testScheduler)
            h.repo.assistantMode.test {
                events.forEach { h.apply(it) }
                val values = cancelAndConsumeRemainingEvents()
                    .filterIsInstance<Event.Item<AssistantMode>>()
                    .map { it.value }

                assertTrue(values.isNotEmpty())
                assertTrue(values.all { it in AssistantMode.entries })
                values.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b, "$values para $events") }
            }
        }
    }

    // ---------- Property 10 ----------

    // Feature: kasko-hybrid-assistant, Property 10: Sem rede ou timeout nunca usa resposta da nuvem
    @Test
    fun `sem rede validada a nuvem nao e chamada`(): Unit = runTest(timeout = TIMEOUT) {
        val offlineStatus = Arb.enum<NetworkType>()
        checkAll(ITERATIONS, offlineStatus, arbCloudSteps(1..3), arbNoIntentSentence()) { type, steps, text ->
            val h = Harness(testScheduler)
            h.connectivity.setStatus(type, validated = false)
            h.cloud.enqueueAll(steps)

            val reply = h.repo.send(text) as AssistantReply.Text

            assertEquals(0, h.cloud.generateCallCount)
            assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
            assertEquals("$FALLBACK_NOTICE_TEXT Resposta local: $text", reply.spokenText)
        }
    }

    // Feature: kasko-hybrid-assistant, Property 10: Sem rede ou timeout nunca usa resposta da nuvem
    @Test
    fun `nuvem acima do Cloud_Timeout responde pelo local e descarta o conteudo tardio`(): Unit =
        runTest(timeout = TIMEOUT) {
            val lateDelay = Arb.long(CLOUD_TIMEOUT_MILLIS + 1..CLOUD_TIMEOUT_MILLIS * 4)
            checkAll(ITERATIONS, arbCloudResult(), lateDelay, arbNoIntentSentence()) { result, delay, text ->
                val h = Harness(testScheduler)
                h.cloud.enqueue(result, delayMillis = delay)

                val reply = h.repo.send(text) as AssistantReply.Text
                testScheduler.advanceUntilIdle()

                assertEquals(AssistantMode.OFFLINE_EDGE, reply.mode)
                assertEquals("$FALLBACK_NOTICE_TEXT Resposta local: $text", reply.spokenText)
                assertEquals(1, h.local.generateCallCount)
                assertEquals(0, h.cloud.completedCount)
                assertEquals(1, h.cloud.cancelledCount)
                if (result is CloudResult.Success) {
                    assertTrue(h.memory.current.none { it.text == result.text })
                }
                assertEquals(
                    listOf(Role.USER to text, Role.ASSISTANT to reply.spokenText),
                    h.memory.current.map { it.role to it.text },
                )
            }
        }

    // ---------- Property 18 ----------

    // Feature: kasko-hybrid-assistant, Property 18: Texto sem intenção vai ao modelo local intacto
    @Test
    fun `texto sem intencao chega intacto ao modelo local e acao valida executa uma vez sem o modelo`(): Unit =
        runTest(timeout = TIMEOUT) {
            val sentence = Arb.choice(arbNoIntentSentence(), Arb.element(ACTION_PHRASES))
            val padding = Arb.element("", " ", "  ", "\n", "\t ", " \n ")
            checkAll(ITERATIONS, sentence, padding, padding, Arb.element(LocalRoute.entries)) { s, before, after, route ->
                val h = Harness(testScheduler)
                when (route) {
                    LocalRoute.FORCED_OFFLINE -> h.settings.set(h.settings.current.copy(forcedOffline = true))
                    LocalRoute.NO_NETWORK -> h.connectivity.setOnline(false)
                    LocalRoute.NO_CONSENT -> h.settings.set(h.settings.current.copy(privacyConsentAccepted = false))
                }
                val raw = before + s + after
                val trimmed = raw.trim()
                val parsed = RegexOfflineIntentParser().parse(trimmed, h.clock.localDateTime())

                h.repo.send(raw)

                when (parsed) {
                    ParseResult.NoIntent -> {
                        assertEquals(trimmed, h.local.requests.single().userMessage)
                        assertEquals(0, h.executor.executeCallCount)
                    }
                    is ParseResult.Action -> {
                        assertEquals(listOf(parsed.action), h.executor.executedActions)
                        assertEquals(ActionOrigin.OFFLINE_PARSER, h.executor.executions.single().origin)
                        assertEquals(0, h.local.generateCallCount)
                    }
                    is ParseResult.InvalidParameter -> error("gerador produziu parâmetro inválido: '$trimmed'")
                }
            }
        }

    // ---------- Property 23 ----------

    // Feature: kasko-hybrid-assistant, Property 23: Pedido à nuvem contém persona, memória completa e ferramentas
    @Test
    fun `pedido a nuvem leva persona memoria completa em ordem e uma ferramenta por acao`(): Unit =
        runTest(timeout = TIMEOUT) {
            checkAll(ITERATIONS, arbChatHistory(0..15), arbPlainSentence()) { history, text ->
                val h = Harness(testScheduler, initialMemory = history)
                val before = h.memory.current

                h.repo.send(text)

                val request = h.cloud.requests.single()
                val userMessage = h.memory.appended.first()
                assertEquals(Role.USER, userMessage.role)
                assertEquals(text, userMessage.text)
                assertEquals((before + userMessage).takeLast(MEMORY_CAPACITY), request.history)
                request.history.zipWithNext().forEach { (a, b) -> assertTrue(a.timestampMillis <= b.timestampMillis) }
                assertEquals(PersonaPrompt.BASE, request.systemInstruction)
                assertEquals(h.executor.supportedTools, request.tools)
                assertEquals(TestToolDefinitions.names, request.tools.map { it.name }.toSet())
                assertEquals(DEVICE_ACTION_COUNT, request.tools.size)
            }
        }

    // =============================================================================================
    // Infraestrutura
    // =============================================================================================

    /** Repositório novo com fakes novos sobre o tempo virtual do [scheduler]. */
    private class Harness(
        scheduler: TestCoroutineScheduler,
        initialMemory: List<ChatMessage> = emptyList(),
        settings: SettingsSnapshot = SettingsSnapshot(privacyConsentAccepted = true),
    ) {
        val cloud = FakeCloudLlmDataSource()
        val local = FakeLocalLlmDataSource()
        val connectivity = FakeConnectivityMonitor()
        val memory = InMemoryConversationMemory(initialMemory)
        val settings = FakeSettingsRepository(settings)
        val keys = FakeApiKeyStore(KEY)
        val executor = FakeDeviceActionExecutor()
        val clock = FakeClock.virtual(scheduler)
        val sanitizer: ModeProbeSanitizer = ModeProbeSanitizer { repo.assistantMode.value }
        val repo: HybridAssistantRepositoryImpl = HybridAssistantRepositoryImpl(
            cloud, local, connectivity, memory, this.settings, keys, RegexOfflineIntentParser(), executor,
            sanitizer, clock, cloudTimeoutMillis = CLOUD_TIMEOUT_MILLIS,
        )

        /** Verdadeiro quando o próximo `send` chegará a chamar a nuvem. Lê o monitor: não usar na Property 8. */
        fun cloudWillBeCalled(): Boolean {
            val s = settings.current
            return !s.forcedOffline && s.privacyConsentAccepted && keys.storedKey?.isNotBlank() == true &&
                connectivity.isValidatedInternet.value
        }

        /** Prepara rede, chave e fila da nuvem para o resultado do [turn]. */
        fun arrange(turn: Turn) {
            connectivity.setOnline(turn.outcome != Outcome.NO_NETWORK)
            keys.setKey(if (turn.outcome == Outcome.MISSING_KEY) null else KEY)
            if (!cloudWillBeCalled()) return
            when (turn.outcome) {
                Outcome.SUCCESS -> cloud.enqueue(CloudResult.Success(turn.cloudText), turn.delayMillis)
                Outcome.TIMEOUT -> cloud.enqueue(CloudResult.Success(turn.cloudText), turn.delayMillis)
                Outcome.NO_NETWORK, Outcome.MISSING_KEY -> Unit
                else -> cloud.enqueue(CloudResult.Failure(FallbackCause.valueOf(turn.outcome.name)), turn.delayMillis)
            }
        }

        suspend fun apply(event: RoutingEvent) {
            when (event) {
                is RoutingEvent.Send -> {
                    arrange(event.turn)
                    repo.send(event.turn.text)
                }
                is RoutingEvent.SetForced -> {
                    settings.set(settings.current.copy(forcedOffline = event.enabled))
                    repo.onForcedOfflineChanged(event.enabled)
                }
                is RoutingEvent.SetConsent -> settings.set(settings.current.copy(privacyConsentAccepted = event.accepted))
            }
        }
    }

    /** Sanitizador real que registra o modo do repositório no momento da entrega. */
    private class ModeProbeSanitizer(private val probe: () -> AssistantMode) : ResponseSanitizer {
        private val delegate = MarkdownResponseSanitizer()
        val modesAtSanitize = mutableListOf<AssistantMode>()
        override fun sanitize(text: String): String {
            modesAtSanitize += probe()
            return delegate.sanitize(text)
        }
    }

    /** Resultado simulado de um pedido online (Property 6). */
    private enum class Outcome { SUCCESS, NO_NETWORK, MISSING_KEY, INVALID_KEY, TIMEOUT, IO, SSL, HTTP_429, HTTP_500, HTTP_503 }

    private data class Turn(val text: String, val outcome: Outcome, val cloudText: String, val delayMillis: Long)

    private sealed interface RoutingEvent {
        data class Send(val turn: Turn) : RoutingEvent
        data class SetForced(val enabled: Boolean) : RoutingEvent
        data class SetConsent(val accepted: Boolean) : RoutingEvent
    }

    private data class P1Turn(val text: String, val step: CloudStep, val forced: Boolean, val online: Boolean)

    private enum class KeyState { PRESENT, ABSENT, CORRUPTED }

    private data class P8Turn(
        val text: String,
        val step: CloudStep,
        val network: NetworkType,
        val key: KeyState,
        val consent: Boolean,
    )

    private enum class LocalRoute { FORCED_OFFLINE, NO_NETWORK, NO_CONSENT }

    /** Respostas de modelo que não devem ser faladas nem persistidas (Property 4). */
    private sealed interface BadOutcome {
        data class CloudMarkdownOnly(val markdown: String) : BadOutcome
        data class LocalMarkdownOnly(val markdown: String) : BadOutcome
        data class LocalFailure(val error: LocalError) : BadOutcome
        data class CancelledCloud(val delayMillis: Long) : BadOutcome
        data class CancelledLocal(val delayMillis: Long) : BadOutcome
    }

    private companion object {
        const val ITERATIONS = 100
        const val KEY = "chave-de-teste"
        const val MEMORY_CAPACITY = 10
        const val DEVICE_ACTION_COUNT = 12
        val TIMEOUT = 5.minutes

        val FIXED_ERROR_TEXTS = setOf(NO_MODEL_TEXT, CONTEXT_LIMIT_TEXT, GENERATION_FAILED_TEXT)

        /** Frases que o parser reconhece como Device_Action (mesmos modelos do PhraseGenerator). */
        val ACTION_PHRASES = listOf(
            "liga a lanterna", "desliga a lanterna", "acende a lanterna", "apaga a lanterna",
            "quanto tem de bateria", "como está a bateria", "que horas são", "que dia é hoje",
            "abre o Wi-Fi", "abre o Bluetooth", "ativa o bluetooth",
        )

        /** Linhas só com marcação Markdown ou espaços. */
        val MARKDOWN_ONLY_LINES = listOf("```", "```kotlin", "~~~", "---", "| --- | --- |", "#", "## ", "**", "****", "|", "| |", "- ", "  ", "")

        private val parser = RegexOfflineIntentParser()
        private val fixedNow = FakeClock().localDateTime()

        fun arbNoIntentSentence(): Arb<String> =
            arbPlainSentence().filter { parser.parse(it.trim(), fixedNow) is ParseResult.NoIntent }

        fun arbMarkdownOnly(): Arb<String> =
            Arb.list(Arb.element(MARKDOWN_ONLY_LINES), 1..5)
                .map { it.joinToString("\n") }
                .filter { MarkdownResponseSanitizer().sanitize(it).isBlank() }

        fun arbBadOutcome(): Arb<BadOutcome> = Arb.choice<BadOutcome>(
            arbMarkdownOnly().map { BadOutcome.CloudMarkdownOnly(it) },
            arbMarkdownOnly().map { BadOutcome.LocalMarkdownOnly(it) },
            Arb.choice<LocalError>(
                arbChatText().map { LocalError.GenerationFailed(it) },
                Arb.element(LocalError.ContextLimitExceeded, LocalError.NoActiveModel),
                Arb.enum<LoadFailureCause>().map { LocalError.LoadFailed(it) },
            ).map { BadOutcome.LocalFailure(it) },
            Arb.long(1L until CLOUD_TIMEOUT_MILLIS).map { BadOutcome.CancelledCloud(it) },
            Arb.long(1L..10_000L).map { BadOutcome.CancelledLocal(it) },
        )

        fun arbTurn(): Arb<Turn> = arbitrary {
            val outcome = Arb.enum<Outcome>().bind()
            val delay = if (outcome == Outcome.TIMEOUT) {
                Arb.long(CLOUD_TIMEOUT_MILLIS + 1..CLOUD_TIMEOUT_MILLIS * 4).bind()
            } else {
                Arb.long(0L until CLOUD_TIMEOUT_MILLIS).bind()
            }
            Turn(arbPlainSentence().bind(), outcome, arbChatText().bind(), delay)
        }

        fun arbEvent(): Arb<RoutingEvent> = Arb.choice<RoutingEvent>(
            arbTurn().map { RoutingEvent.Send(it) },
            arbTurn().map { RoutingEvent.Send(it) },
            arbTurn().map { RoutingEvent.Send(it) },
            Arb.boolean().map { RoutingEvent.SetForced(it) },
            Arb.boolean().map { RoutingEvent.SetConsent(it) },
        )

        /** Eventos finais que deixam o modo em OFFLINE_EDGE com o Forced_Offline_Mode desligado. */
        fun arbGoOffline(): Arb<List<RoutingEvent>> = arbitrary {
            val turn = arbTurn().bind()
            when (Arb.int(0..1).bind()) {
                0 -> {
                    val failure = Arb.element(Outcome.entries - Outcome.SUCCESS).bind()
                    val delay = if (failure == Outcome.TIMEOUT) CLOUD_TIMEOUT_MILLIS + 1 else turn.delayMillis
                    listOf(RoutingEvent.Send(turn.copy(outcome = failure, delayMillis = delay)))
                }
                else -> listOf(RoutingEvent.SetForced(true), RoutingEvent.Send(turn), RoutingEvent.SetForced(false))
            }
        }

        fun AssistantReply.hasNoticeFlag(): Boolean =
            this is AssistantReply.Text && ReplyNotice.FALLBACK_NOTICE_INCLUDED in notices

        fun AssistantReply.startsWithNotice(): Boolean =
            this is AssistantReply.Text && spokenText.startsWith(FALLBACK_NOTICE_TEXT)
    }
}
