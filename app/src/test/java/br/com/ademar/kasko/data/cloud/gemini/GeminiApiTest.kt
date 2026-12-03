package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.ContentDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ErrorDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ErrorEnvelope
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentRequest
import br.com.ademar.kasko.data.cloud.gemini.dto.PartDto
import br.com.ademar.kasko.domain.model.FallbackCause
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class GeminiApiTest {

    private val request = GenerateContentRequest(
        systemInstruction = ContentDto(parts = listOf(PartDto(text = "sistema"))),
        contents = listOf(ContentDto(ContentDto.ROLE_USER, listOf(PartDto(text = "oi"))).toJsonObject()),
    )

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private val invalidKeyBody = """
        {"error":{"code":400,"message":"API key not valid. Please pass a valid API key.",
        "status":"INVALID_ARGUMENT","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo",
        "reason":"API_KEY_INVALID","domain":"googleapis.com","metadata":{"service":"x"}}]}}
    """.trimIndent()

    private fun api(handler: MockRequestHandler): Pair<GeminiApi, MockEngine> {
        val engine = MockEngine(handler)
        return GeminiApi(createGeminiHttpClient(engine)) to engine
    }

    @Test
    fun `sends key header over https and parses success`() = runTest {
        val (api, engine) = api {
            respond(
                """{"candidates":[{"content":{"role":"model","parts":[{"text":"Olá!"}]},"finishReason":"STOP"}]}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        val result = api.generateContent("chave-secreta", request)

        val sent = engine.requestHistory.single()
        assertEquals("chave-secreta", sent.headers[GeminiApi.API_KEY_HEADER])
        assertEquals(URLProtocol.HTTPS, sent.url.protocol)
        assertEquals(GeminiConfig.GENERATE_CONTENT_URL, sent.url.toString())
        assertTrue(result is GeminiCallResult.Success)
        val text = (result as GeminiCallResult.Success).response.candidates.single().parsedContent()!!.parts.single().text
        assertEquals("Olá!", text)
    }

    @Test
    fun `rejects http url before sending`() = runTest {
        val engine = MockEngine { respond("{}", HttpStatusCode.OK, jsonHeaders) }
        val api = GeminiApi(createGeminiHttpClient(engine), url = "http://generativelanguage.googleapis.com/x")

        val result = api.generateContent("k", request)

        assertEquals(GeminiCallResult.Failure(FallbackCause.SSL), result)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun `client plugin rejects cleartext requests before the engine`() = runTest {
        val engine = MockEngine { respond("{}", HttpStatusCode.OK, jsonHeaders) }
        val client = createGeminiHttpClient(engine)

        assertThrows<CleartextRequestRejectedException> { client.get("http://example.com/") }
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun `400 with API_KEY_INVALID maps to INVALID_KEY`() = runTest {
        val (api, _) = api { respond(invalidKeyBody, HttpStatusCode.BadRequest, jsonHeaders) }

        assertEquals(GeminiCallResult.Failure(FallbackCause.INVALID_KEY, 400), api.generateContent("k", request))
    }

    @ParameterizedTest
    @CsvSource("400,IO", "401,INVALID_KEY", "403,INVALID_KEY", "404,IO", "429,HTTP_429", "500,HTTP_500", "502,HTTP_500", "503,HTTP_503", "504,HTTP_500")
    fun `http status maps to fallback cause`(status: Int, expected: FallbackCause) = runTest {
        val body = """{"error":{"code":$status,"message":"falha","status":"X"}}"""
        val (api, _) = api { respond(body, HttpStatusCode.fromValue(status), jsonHeaders) }

        assertEquals(GeminiCallResult.Failure(expected, status), api.generateContent("k", request))
    }

    @Test
    fun `non json error body still maps by status`() = runTest {
        val (api, _) = api { respond("<html>erro</html>", HttpStatusCode.ServiceUnavailable) }

        assertEquals(GeminiCallResult.Failure(FallbackCause.HTTP_503, 503), api.generateContent("k", request))
    }

    @Test
    fun `tls and certificate failures map to SSL`() = runTest {
        val errors = listOf(
            SSLHandshakeException("handshake"),
            SSLPeerUnverifiedException("peer"),
            IOException("wrapped", CertificateException("cert")),
        )
        for (error in errors) {
            val (api, _) = api { throw error }
            assertEquals(GeminiCallResult.Failure(FallbackCause.SSL), api.generateContent("k", request), "$error")
        }
    }

    @Test
    fun `io and socket timeout failures map to IO`() = runTest {
        val errors = listOf(IOException("reset"), SocketTimeoutException("timeout"), KtorSocketTimeoutException("ktor timeout", null))
        for (error in errors) {
            val (api, _) = api { throw error }
            assertEquals(GeminiCallResult.Failure(FallbackCause.IO), api.generateContent("k", request), "$error")
        }
    }

    @Test
    fun `malformed success body maps to IO`() = runTest {
        val (api, _) = api { respond("não é json", HttpStatusCode.OK, jsonHeaders) }

        assertEquals(GeminiCallResult.Failure(FallbackCause.IO), api.generateContent("k", request))
    }

    @Test
    fun `cancellation propagates`() = runTest {
        val (api, _) = api { throw CancellationException("cancelado") }

        assertThrows<CancellationException> { api.generateContent("k", request) }
    }

    @Test
    fun `pure mapper handles invalid key detection and success`() {
        assertNull(GeminiErrorMapper.mapHttpStatus(200, null))
        val byReason = ErrorEnvelope(
            ErrorDto(400, "x", "FAILED_PRECONDITION", listOf(buildJsonObject { put("reason", JsonPrimitive("API_KEY_INVALID")) })),
        )
        assertEquals(FallbackCause.INVALID_KEY, GeminiErrorMapper.mapHttpStatus(400, byReason))
        val byMessage = ErrorEnvelope(ErrorDto(400, "API key not valid. Please pass a valid API key.", "INVALID_ARGUMENT"))
        assertEquals(FallbackCause.INVALID_KEY, GeminiErrorMapper.mapHttpStatus(400, byMessage))
        val badRequest = ErrorEnvelope(ErrorDto(400, "Invalid JSON payload", "INVALID_ARGUMENT"))
        assertEquals(FallbackCause.IO, GeminiErrorMapper.mapHttpStatus(400, badRequest))
        assertEquals(FallbackCause.IO, GeminiErrorMapper.mapHttpStatus(400, null))
    }
}
