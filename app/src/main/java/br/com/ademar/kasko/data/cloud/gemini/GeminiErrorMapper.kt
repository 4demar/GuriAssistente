package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.ErrorEnvelope
import br.com.ademar.kasko.domain.model.FallbackCause
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/**
 * Mapeamento puro de falhas da API Gemini para [FallbackCause] (Requisitos 5.7, 6.4, 16.5).
 */
object GeminiErrorMapper {

    const val REASON_API_KEY_INVALID = "API_KEY_INVALID"
    private const val STATUS_INVALID_ARGUMENT = "INVALID_ARGUMENT"
    private const val INVALID_KEY_MESSAGE = "api key not valid"

    /**
     * Retorna `null` para status 2xx; caso contrário a causa de fallback.
     *
     * - 401, 403 → [FallbackCause.INVALID_KEY].
     * - 400 com `reason == API_KEY_INVALID` em `details` (ou `INVALID_ARGUMENT` com a mensagem
     *   "API key not valid") → [FallbackCause.INVALID_KEY]; outros 400 → [FallbackCause.IO]
     *   (pedido malformado, tratado como falha genérica que dispara o fallback).
     * - 429 → [FallbackCause.HTTP_429]; 503 → [FallbackCause.HTTP_503]; 500 e demais 5xx →
     *   [FallbackCause.HTTP_500].
     * - Qualquer outro status não 2xx (3xx, 404, ...) → [FallbackCause.IO].
     */
    fun mapHttpStatus(status: Int, error: ErrorEnvelope?): FallbackCause? = when {
        status in 200..299 -> null
        status == 401 || status == 403 -> FallbackCause.INVALID_KEY
        status == 400 -> if (isInvalidKey(error)) FallbackCause.INVALID_KEY else FallbackCause.IO
        status == 429 -> FallbackCause.HTTP_429
        status == 503 -> FallbackCause.HTTP_503
        status in 500..599 -> FallbackCause.HTTP_500
        else -> FallbackCause.IO
    }

    /**
     * Mapeia uma exceção do transporte. Erros de TLS e de certificado são verificados primeiro
     * em toda a cadeia de causas, porque [SSLException] também é uma [IOException].
     * Tempo esgotado do socket ou do pedido, demais [IOException] e qualquer outra falha
     * (ex.: corpo 200 malformado) → [FallbackCause.IO].
     */
    fun mapException(error: Throwable): FallbackCause = when {
        error.causeChain().any { it is SSLException || it is CertificateException } -> FallbackCause.SSL
        else -> FallbackCause.IO
    }

    private fun isInvalidKey(error: ErrorEnvelope?): Boolean {
        val dto = error?.error ?: return false
        val byReason = dto.details.any { detail ->
            (detail["reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content == REASON_API_KEY_INVALID
        }
        val byMessage = dto.status == STATUS_INVALID_ARGUMENT &&
            dto.message.lowercase().contains(INVALID_KEY_MESSAGE)
        return byReason || byMessage
    }

    private fun Throwable.causeChain(): Sequence<Throwable> {
        val seen = mutableSetOf<Throwable>()
        return generateSequence(this) { it.cause }.takeWhile { seen.add(it) }
    }
}
