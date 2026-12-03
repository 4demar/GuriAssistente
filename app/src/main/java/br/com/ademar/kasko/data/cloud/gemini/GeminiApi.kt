package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.ErrorEnvelope
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentRequest
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentResponse
import br.com.ademar.kasko.domain.model.FallbackCause
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException

/** Resultado de uma chamada `generateContent`. */
sealed interface GeminiCallResult {
    data class Success(val response: GenerateContentResponse) : GeminiCallResult

    /** [httpStatus] é nulo quando a falha ocorreu antes de haver resposta HTTP. */
    data class Failure(val cause: FallbackCause, val httpStatus: Int? = null) : GeminiCallResult
}

/**
 * Chamada REST única ao endpoint `generateContent` (Requisitos 16.4, 16.5, 5.7, 6.4).
 *
 * Não aplica prazo: o `withTimeout` de 5 s (ou 15 s no teste de conexão) fica com quem chama.
 * [CancellationException] (incluindo `TimeoutCancellationException`) é sempre propagada.
 * A API Key vai só no cabeçalho `x-goog-api-key` e nunca é registrada em log.
 */
class GeminiApi(
    private val http: HttpClient,
    private val url: String = GeminiConfig.GENERATE_CONTENT_URL,
) {

    suspend fun generateContent(apiKey: String, request: GenerateContentRequest): GeminiCallResult {
        // Rejeita URL sem HTTPS antes de qualquer envio (16.4).
        if (!url.startsWith(HTTPS_PREFIX, ignoreCase = true)) {
            return GeminiCallResult.Failure(FallbackCause.SSL)
        }
        return try {
            val response = http.post(url) {
                header(API_KEY_HEADER, apiKey)
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            val status = response.status.value
            val body = response.bodyAsText()
            val cause = GeminiErrorMapper.mapHttpStatus(status, parseError(body, status))
            if (cause == null) {
                GeminiCallResult.Success(GeminiJson.decodeFromString(GenerateContentResponse.serializer(), body))
            } else {
                GeminiCallResult.Failure(cause, status)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GeminiCallResult.Failure(GeminiErrorMapper.mapException(e))
        }
    }

    private fun parseError(body: String, status: Int): ErrorEnvelope? {
        if (status in 200..299) return null
        return runCatching { GeminiJson.decodeFromString(ErrorEnvelope.serializer(), body) }.getOrNull()
    }

    companion object {
        const val API_KEY_HEADER = "x-goog-api-key"
        private const val HTTPS_PREFIX = "https://"
    }
}
