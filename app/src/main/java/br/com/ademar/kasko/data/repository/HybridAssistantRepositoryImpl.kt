package br.com.ademar.kasko.data.repository

import br.com.ademar.kasko.domain.logic.CloudDeadline
import br.com.ademar.kasko.domain.logic.FallbackPolicy
import br.com.ademar.kasko.domain.logic.InvalidReason
import br.com.ademar.kasko.domain.logic.OfflineIntentParser
import br.com.ademar.kasko.domain.logic.ParseResult
import br.com.ademar.kasko.domain.logic.PersonaPrompt
import br.com.ademar.kasko.domain.logic.ResponseSanitizer
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import br.com.ademar.kasko.domain.repository.Clock
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConnectivityMonitor
import br.com.ademar.kasko.domain.repository.ConversationMemory
import br.com.ademar.kasko.domain.repository.DeviceActionExecutor
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.LocalRequest
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.net.ssl.SSLException

/**
 * Roteamento híbrido nuvem/local (Requisitos 1, 5, 6, 9, 10 e 16; fluxo do design).
 *
 * Ordem de decisão de cada pedido, serializada por um [Mutex]:
 * 1. Persiste a mensagem do usuário (mantida mesmo se o resto falhar).
 * 2. Forced_Offline_Mode → rota local sem consultar rede nem nuvem e sem Fallback_Notice (6.12).
 * 3. Consentimento de privacidade recusado → rota local sem rede, aviso `PRIVACY_CONSENT_REQUIRED` (16.8).
 * 4. API Key ausente ou corrompida → Fallback_Trigger `MISSING_KEY` sem chamar a nuvem (5.6, 16.10).
 * 5. Rede sem internet validada → Fallback_Trigger `NO_NETWORK` (6.1, 6.2).
 * 6. Nuvem dentro do [CloudDeadline]; estouro → `TIMEOUT` com descarte do conteúdo tardio (6.3, 6.4).
 *
 * A rota local passa primeiro pelo [OfflineIntentParser] (9.1–9.4, 9.8, 9.9) e, sem intenção, pelo
 * modelo local com a persona offline (1.5, 10.5). O texto final é sanitizado; se ficar vazio, devolve
 * [AssistantReply.Empty] sem persistir (1.8, 10.2). Respostas fixas de erro também não são persistidas
 * (10.2). Toda chamada a [send] devolve exatamente uma [AssistantReply] (6.15); só
 * `CancellationException` sai daqui.
 */
class HybridAssistantRepositoryImpl(
    private val cloud: CloudLlmDataSource,
    private val local: LocalLlmDataSource,
    private val connectivity: ConnectivityMonitor,
    private val memory: ConversationMemory,
    private val settings: SettingsRepository,
    private val apiKeyStore: ApiKeyStore,
    private val intentParser: OfflineIntentParser,
    private val executor: DeviceActionExecutor,
    private val sanitizer: ResponseSanitizer,
    private val clock: Clock,
    private val cloudTimeoutMillis: Long,
    initialMode: AssistantMode = AssistantMode.ONLINE_CLOUD,
) : HybridAssistantRepository {

    @Inject
    constructor(
        cloud: CloudLlmDataSource,
        local: LocalLlmDataSource,
        connectivity: ConnectivityMonitor,
        memory: ConversationMemory,
        settings: SettingsRepository,
        apiKeyStore: ApiKeyStore,
        intentParser: OfflineIntentParser,
        executor: DeviceActionExecutor,
        sanitizer: ResponseSanitizer,
        clock: Clock,
    ) : this(
        cloud, local, connectivity, memory, settings, apiKeyStore, intentParser, executor, sanitizer, clock,
        CloudDeadline.CLOUD_TIMEOUT_MILLIS,
    )

    private val policy = FallbackPolicy(initialMode)
    private val mutex = Mutex()
    private val forcedLock = Any()
    private var forcedOfflineApplied: Boolean? = null

    /** StateFlow: emite só em mudança (6.6). */
    override val assistantMode: StateFlow<AssistantMode> = policy.mode

    override val localModelLoading: Flow<Boolean> = local.isLoading

    override suspend fun onForcedOfflineChanged(enabled: Boolean) = applyForcedOffline(enabled)

    override suspend fun send(userText: String): AssistantReply = mutex.withLock {
        try {
            process(userText.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nenhuma exceção escapa: resposta fixa de erro, não persistida (10.2).
            AssistantReply.Text(UNEXPECTED_ERROR_TEXT, policy.mode.value)
        }
    }

    // ---------- Roteamento ----------

    private suspend fun process(text: String): AssistantReply {
        if (text.isEmpty()) return AssistantReply.Empty(policy.mode.value)

        val snapshot = settings.settings.first()
        applyForcedOffline(snapshot.forcedOffline)

        // A mensagem do usuário fica na memória mesmo que o resto do pedido falhe (5.7, 16.5).
        memory.append(
            ChatMessage(role = Role.USER, text = text, timestampMillis = clock.nowMillis(), mode = policy.mode.value),
        )

        val raw: RawReply = when {
            snapshot.forcedOffline -> runLocalPath(text, applyNotice = true)
            !snapshot.privacyConsentAccepted -> {
                policy.onLocalWithoutCloudAttempt()
                runLocalPath(text, applyNotice = false).plus(ReplyNotice.PRIVACY_CONSENT_REQUIRED)
            }
            else -> routeOnline(text)
        }
        return deliver(raw)
    }

    private suspend fun routeOnline(text: String): RawReply {
        val apiKey = when (val read = apiKeyStore.read()) {
            is ApiKeyReadResult.Present ->
                read.key.trim().ifEmpty { null }
                    ?: return fallback(text, FallbackCause.MISSING_KEY, ReplyNotice.API_KEY_MISSING_SHORTCUT)
            ApiKeyReadResult.None ->
                return fallback(text, FallbackCause.MISSING_KEY, ReplyNotice.API_KEY_MISSING_SHORTCUT)
            ApiKeyReadResult.Corrupted ->
                return fallback(text, FallbackCause.MISSING_KEY, ReplyNotice.API_KEY_RESET_REQUIRED)
        }

        if (!connectivity.isValidatedInternet.value) return fallback(text, FallbackCause.NO_NETWORK)

        return when (val result = tryCloud(apiKey)) {
            is CloudResult.Success -> {
                policy.onCloudSuccess() // 6.11: antes de entregar
                RawReply(result.text, AssistantMode.ONLINE_CLOUD, persist = true)
            }
            CloudResult.ToolLoopLimitExceeded -> {
                // A nuvem respondeu dentro do prazo: não é Fallback_Trigger (5.9).
                policy.onCloudSuccess()
                RawReply(
                    TOOL_LOOP_LIMIT_TEXT,
                    AssistantMode.ONLINE_CLOUD,
                    persist = false,
                    notices = setOf(ReplyNotice.ACTION_NOT_COMPLETED),
                )
            }
            is CloudResult.Failure -> fallback(text, result.cause, *noticeFor(result.cause))
        }
    }

    /** Chama a nuvem com o Cloud_Timeout; exceções inesperadas viram causas de fallback. */
    private suspend fun tryCloud(apiKey: String): CloudResult {
        val request = CloudRequest(
            apiKey = apiKey,
            systemInstruction = PersonaPrompt.forMode(AssistantMode.ONLINE_CLOUD),
            history = memory.snapshot(),
            tools = executor.supportedTools,
        )
        return try {
            when (val outcome = CloudDeadline(clock, cloudTimeoutMillis).run { cloud.generate(request) }) {
                is CloudDeadline.Outcome.Completed -> outcome.value
                // Resultado tardio já foi descartado pelo CloudDeadline (6.3, 6.4).
                CloudDeadline.Outcome.TimedOut -> CloudResult.Failure(FallbackCause.TIMEOUT)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SSLException) {
            CloudResult.Failure(FallbackCause.SSL)
        } catch (e: IOException) {
            CloudResult.Failure(FallbackCause.IO)
        } catch (e: Exception) {
            CloudResult.Failure(FallbackCause.IO)
        }
    }

    private suspend fun fallback(text: String, cause: FallbackCause, vararg notices: ReplyNotice): RawReply {
        policy.onFallbackTrigger(cause) // conteúdo parcial da nuvem nunca chega aqui (6.4)
        return runLocalPath(text, applyNotice = true).plus(*notices)
    }

    // ---------- Rota local ----------

    private suspend fun runLocalPath(text: String, applyNotice: Boolean): RawReply {
        val reply = when (val parsed = intentParser.parse(text, clock.localDateTime())) {
            is ParseResult.Action -> {
                // Executa uma única vez e responde pelo resultado, sem o modelo local (9.3, 9.9).
                val result = executor.execute(parsed.action, ActionOrigin.OFFLINE_PARSER)
                localReply(result.description, persist = true)
            }
            is ParseResult.InvalidParameter -> localReply(invalidParameterText(parsed), persist = true) // 9.8
            ParseResult.NoIntent -> runLocalModel(text) // 9.4
        }
        return reply.copy(applyNotice = applyNotice)
    }

    private suspend fun runLocalModel(text: String): RawReply {
        if (!local.isAvailable()) return noModelReply()
        val request = LocalRequest(
            systemInstruction = PersonaPrompt.forMode(AssistantMode.OFFLINE_EDGE),
            history = memory.snapshot(),
            userMessage = text,
        )
        return when (val result = local.generate(request)) {
            is LocalResult.Ok -> localReply(result.value, persist = true)
            is LocalResult.Err -> when (result.error) {
                LocalError.NoActiveModel -> noModelReply()
                is LocalError.LoadFailed ->
                    noModelReply().plus(ReplyNotice.MODEL_LOAD_FAILED)
                LocalError.ContextLimitExceeded -> localReply(CONTEXT_LIMIT_TEXT, persist = false)
                // Conteúdo parcial descartado; o próximo pedido segue normalmente (6.14).
                is LocalError.GenerationFailed -> localReply(GENERATION_FAILED_TEXT, persist = false)
            }
        }
    }

    private fun noModelReply() =
        localReply(NO_MODEL_TEXT, persist = false, notices = setOf(ReplyNotice.MODEL_MANAGEMENT_SHORTCUT)) // 6.13

    private fun localReply(text: String, persist: Boolean, notices: Set<ReplyNotice> = emptySet()) =
        RawReply(text, AssistantMode.OFFLINE_EDGE, persist, notices)

    private fun invalidParameterText(invalid: ParseResult.InvalidParameter): String {
        val reason = when (invalid.reason) {
            InvalidReason.MISSING -> FailureReason.MISSING_PARAMETER
            InvalidReason.OUT_OF_RANGE -> FailureReason.INVALID_PARAMETER
        }
        return ResultDescriptions.failure(reason, invalid.parameter)
    }

    // ---------- Entrega ----------

    private suspend fun deliver(raw: RawReply): AssistantReply {
        val body = sanitizer.sanitize(raw.text).trim()
        // Vazio: não fala nem persiste (1.8, 10.2). O aviso pendente fica para a próxima resposta.
        if (body.isEmpty()) return AssistantReply.Empty(raw.mode)

        val withNotice = raw.applyNotice && policy.consumeNotice() // 6.8, 6.9
        val spoken = if (withNotice) "$FALLBACK_NOTICE_TEXT $body" else body
        val notices = if (withNotice) raw.notices + ReplyNotice.FALLBACK_NOTICE_INCLUDED else raw.notices

        if (raw.persist) {
            memory.append(
                ChatMessage(role = Role.ASSISTANT, text = spoken, timestampMillis = clock.nowMillis(), mode = raw.mode),
            )
        }
        return AssistantReply.Text(spoken, raw.mode, notices)
    }

    private fun applyForcedOffline(enabled: Boolean) {
        synchronized(forcedLock) {
            if (forcedOfflineApplied == enabled) return
            forcedOfflineApplied = enabled
            policy.onForcedOffline(enabled)
        }
    }

    private fun noticeFor(cause: FallbackCause): Array<ReplyNotice> = when (cause) {
        FallbackCause.INVALID_KEY -> arrayOf(ReplyNotice.API_KEY_INVALID_WARNING) // 5.7
        FallbackCause.SSL -> arrayOf(ReplyNotice.SECURE_CONNECTION_FAILED) // 16.5
        FallbackCause.MISSING_KEY -> arrayOf(ReplyNotice.API_KEY_MISSING_SHORTCUT)
        else -> emptyArray()
    }

    /** Resposta antes da sanitização e do Fallback_Notice. */
    private data class RawReply(
        val text: String,
        val mode: AssistantMode,
        val persist: Boolean,
        val notices: Set<ReplyNotice> = emptySet(),
        val applyNotice: Boolean = false,
    ) {
        fun plus(vararg extra: ReplyNotice) = copy(notices = notices + extra)
    }

    companion object {
        /** Fallback_Notice (6.8). */
        const val FALLBACK_NOTICE_TEXT = "Tô sem sinal aqui, assumindo no modo local."

        /** 6.13: sem modelo local ativo ou falha de carga. */
        const val NO_MODEL_TEXT =
            "Tô sem conexão com a nuvem e sem modelo local disponível. Importa um modelo no gerenciamento de modelos."

        /** 6.14: falha durante a geração local. */
        const val GENERATION_FAILED_TEXT = "Bah, não consegui responder agora. Tenta de novo?"

        /** 7.11: persona + mensagem acima do limite de contexto do modelo local. */
        const val CONTEXT_LIMIT_TEXT =
            "Essa mensagem ficou longa demais pro modo local. Tenta dizer de um jeito mais curto."

        /** 5.9: mais de 5 chamadas de função no mesmo pedido. */
        const val TOOL_LOOP_LIMIT_TEXT = "Não consegui concluir essa ação no celular."

        /** Erro inesperado no roteamento. */
        const val UNEXPECTED_ERROR_TEXT = "Deu um problema aqui e não consegui responder. Tenta de novo?"
    }
}
