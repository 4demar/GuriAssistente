package br.com.ademar.kasko.data.cloud.gemini.dto

import br.com.ademar.kasko.data.cloud.gemini.GeminiConfig
import br.com.ademar.kasko.data.cloud.gemini.GeminiJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Corpo do POST `:generateContent` (API REST v1beta).
 *
 * `contents` é uma lista de [JsonObject] brutos: o `content` devolvido pelo modelo
 * é reenviado sem reserialização para preservar `thoughtSignature` e qualquer campo
 * desconhecido. Conteúdos criados pelo app usam [ContentDto.toJsonObject].
 */
@Serializable
data class GenerateContentRequest(
    @SerialName("system_instruction") val systemInstruction: ContentDto,
    val contents: List<JsonObject>,
    val tools: List<ToolDto> = emptyList(),
    val toolConfig: ToolConfigDto = ToolConfigDto(FunctionCallingConfigDto(FunctionCallingConfigDto.MODE_AUTO)),
    val generationConfig: GenerationConfigDto =
        GenerationConfigDto(ThinkingConfigDto(GeminiConfig.THINKING_BUDGET)),
)

/** `role`: `"user"` ou `"model"`; nulo na instrução de sistema. */
@Serializable
data class ContentDto(val role: String? = null, val parts: List<PartDto> = emptyList()) {
    fun toJsonObject(): JsonObject = GeminiJson.encodeToJsonElement(serializer(), this).jsonObject

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_MODEL = "model"

        fun fromJsonObject(json: JsonObject): ContentDto = GeminiJson.decodeFromJsonElement(serializer(), json)
    }
}

@Serializable
data class PartDto(
    val text: String? = null,
    val functionCall: FunctionCallDto? = null,
    val functionResponse: FunctionResponseDto? = null,
    val thought: Boolean? = null,
    val thoughtSignature: String? = null,
)

@Serializable
data class FunctionCallDto(val name: String, val args: JsonObject = JsonObject(emptyMap()))

@Serializable
data class FunctionResponseDto(val name: String, val response: JsonObject)

@Serializable
data class ToolDto(val functionDeclarations: List<FunctionDeclarationDto>)

/** `parameters` é omitido quando nulo (funções sem parâmetros). */
@Serializable
data class FunctionDeclarationDto(
    val name: String,
    val description: String,
    val parameters: JsonObject? = null,
)

@Serializable
data class ToolConfigDto(val functionCallingConfig: FunctionCallingConfigDto)

@Serializable
data class FunctionCallingConfigDto(val mode: String) {
    companion object {
        const val MODE_AUTO = "AUTO"
    }
}

@Serializable
data class GenerationConfigDto(val thinkingConfig: ThinkingConfigDto)

@Serializable
data class ThinkingConfigDto(val thinkingBudget: Int)

@Serializable
data class GenerateContentResponse(val candidates: List<CandidateDto> = emptyList())

/**
 * `content` é mantido bruto para ser reanexado ao histórico sem alteração.
 * [parsedContent] dá a visão tipada (partes `text`, `functionCall`, `thought`).
 */
@Serializable
data class CandidateDto(val content: JsonObject? = null, val finishReason: String? = null) {
    fun parsedContent(): ContentDto? = content?.let(ContentDto::fromJsonObject)
}

@Serializable
data class ErrorEnvelope(val error: ErrorDto)

/**
 * Erro no formato `google.rpc.Status`. `details` fica bruto: a chave inválida chega como
 * 400 `INVALID_ARGUMENT` com um item `ErrorInfo` cujo `reason` é `API_KEY_INVALID`.
 */
@Serializable
data class ErrorDto(
    val code: Int = 0,
    val message: String = "",
    val status: String = "",
    val details: List<JsonObject> = emptyList(),
)
