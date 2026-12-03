package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.ContentDto
import br.com.ademar.kasko.data.cloud.gemini.dto.FunctionCallDto
import br.com.ademar.kasko.data.cloud.gemini.dto.FunctionResponseDto
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentRequest
import br.com.ademar.kasko.data.cloud.gemini.dto.PartDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ToolDto
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.ToolDefinition
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.domain.repository.DeviceActionExecutor
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject

/**
 * [CloudLlmDataSource] sobre a API REST do Gemini (Requisitos 5.3, 5.4, 5.5, 5.8, 5.9, 11.4).
 *
 * Não aplica o Cloud_Timeout de 5 s: o repositório envolve [generate] com `withTimeout`
 * sobre o `CloudDeadline` e o cancelamento é propagado. Só [testConnection] tem prazo
 * próprio ([CONNECTION_TEST_TIMEOUT_MS]). Nenhum log é feito aqui: a API Key e o texto
 * da conversa nunca saem desta classe.
 */
class GeminiRestCloudLlmDataSource internal constructor(
    private val api: GeminiApi,
    private val executor: DeviceActionExecutor,
    private val mapper: ToolCallMapper,
) : CloudLlmDataSource {

    @Inject
    constructor(http: HttpClient, executor: DeviceActionExecutor, mapper: ToolCallMapper) :
        this(GeminiApi(http), executor, mapper)

    override suspend fun generate(request: CloudRequest): CloudResult {
        val systemInstruction = systemContent(request.systemInstruction)
        val tools = toolsOf(request.tools)
        val knownNames = request.tools.mapTo(hashSetOf()) { it.name }
        val contents = request.history.mapTo(mutableListOf(), ::toContent)
        var callCount = 0

        while (true) {
            val body = GenerateContentRequest(systemInstruction, contents.toList(), tools)
            val response = when (val result = api.generateContent(request.apiKey, body)) {
                is GeminiCallResult.Failure -> return CloudResult.Failure(result.cause)
                is GeminiCallResult.Success -> result.response
            }
            val candidate = response.candidates.firstOrNull() ?: return CloudResult.Success("")
            val raw = candidate.content ?: return CloudResult.Success("")
            val parts = try {
                ContentDto.fromJsonObject(raw).parts
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return CloudResult.Failure(FallbackCause.IO)
            }

            val calls = parts.mapNotNull { it.functionCall }
            if (calls.isEmpty()) return CloudResult.Success(finalText(parts))

            // O content do modelo volta sem alteração (preserva thoughtSignature).
            contents += raw
            val responses = ArrayList<PartDto>(calls.size)
            for (call in calls) {
                callCount++
                if (callCount > GeminiConfig.MAX_TOOL_CALLS) return CloudResult.ToolLoopLimitExceeded
                val result = runCall(call, knownNames)
                responses += PartDto(functionResponse = FunctionResponseDto(call.name, responseJson(result)))
            }
            contents += ContentDto(ContentDto.ROLE_USER, responses).toJsonObject()
        }
    }

    override suspend fun testConnection(apiKey: String): ConnectionTestResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return ConnectionTestResult.INVALID_KEY
        val body = GenerateContentRequest(
            systemInstruction = systemContent(CONNECTION_TEST_SYSTEM),
            contents = listOf(ContentDto(ContentDto.ROLE_USER, listOf(PartDto(text = CONNECTION_TEST_PROMPT))).toJsonObject()),
            // toolConfig é sempre enviado; a API recusa functionCallingConfig sem declarações.
            tools = ToolDefinitions.tools,
        )
        val result = withTimeoutOrNull(CONNECTION_TEST_TIMEOUT_MS) { api.generateContent(key, body) }
            ?: return ConnectionTestResult.NO_NETWORK
        return when (result) {
            is GeminiCallResult.Success -> ConnectionTestResult.SUCCESS
            is GeminiCallResult.Failure -> connectionResultOf(result)
        }
    }

    private suspend fun runCall(call: FunctionCallDto, knownNames: Set<String>): DeviceActionResult {
        if (call.name !in knownNames) {
            return ResultDescriptions.failureResult(FailureReason.UNSUPPORTED_FUNCTION, call.name)
        }
        val action = mapper.toAction(call.name, call.args)
            ?: return ResultDescriptions.failureResult(FailureReason.INVALID_PARAMETER)
        return try {
            executor.execute(action, ActionOrigin.CLOUD)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ResultDescriptions.failureResult(FailureReason.UNKNOWN)
        }
    }

    companion object {
        const val CONNECTION_TEST_TIMEOUT_MS = 15_000L
        internal const val CONNECTION_TEST_SYSTEM = "Responda apenas: ok"
        internal const val CONNECTION_TEST_PROMPT = "ping"
        const val RESPONSE_SUCCESS = "success"
        const val RESPONSE_DESCRIPTION = "description"

        private fun systemContent(text: String) = ContentDto(parts = listOf(PartDto(text = text)))

        private fun toolsOf(definitions: List<ToolDefinition>): List<ToolDto> =
            if (definitions.isEmpty()) emptyList()
            else listOf(ToolDto(definitions.map(ToolDefinitions::toFunctionDeclaration)))

        private fun toContent(message: ChatMessage): JsonObject {
            val role = when (message.role) {
                Role.USER -> ContentDto.ROLE_USER
                Role.ASSISTANT -> ContentDto.ROLE_MODEL
            }
            return ContentDto(role, listOf(PartDto(text = message.text))).toJsonObject()
        }

        /** Concatena as partes `text`, ignorando partes de raciocínio (`thought == true`). */
        internal fun finalText(parts: List<PartDto>): String =
            parts.filter { it.thought != true }.mapNotNull { it.text }.joinToString("")

        private fun responseJson(result: DeviceActionResult): JsonObject = buildJsonObject {
            put(RESPONSE_SUCCESS, JsonPrimitive(result.success))
            put(RESPONSE_DESCRIPTION, JsonPrimitive(result.description))
        }

        /**
         * Categorias do teste de conexão (11.4). Falhas sem resposta HTTP (rede, TLS) viram
         * `NO_NETWORK`; outros status HTTP não mapeados (`IO` com status) viram `SERVER_ERROR`.
         */
        internal fun connectionResultOf(failure: GeminiCallResult.Failure): ConnectionTestResult =
            when (failure.cause) {
                FallbackCause.INVALID_KEY, FallbackCause.MISSING_KEY -> ConnectionTestResult.INVALID_KEY
                FallbackCause.HTTP_429 -> ConnectionTestResult.RATE_LIMITED
                FallbackCause.HTTP_500, FallbackCause.HTTP_503 -> ConnectionTestResult.SERVER_ERROR
                FallbackCause.IO ->
                    if (failure.httpStatus != null) ConnectionTestResult.SERVER_ERROR else ConnectionTestResult.NO_NETWORK
                FallbackCause.NO_NETWORK, FallbackCause.TIMEOUT, FallbackCause.SSL -> ConnectionTestResult.NO_NETWORK
            }
    }
}
