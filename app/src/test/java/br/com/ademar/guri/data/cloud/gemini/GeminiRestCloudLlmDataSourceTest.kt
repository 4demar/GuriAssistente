package br.com.ademar.guri.data.cloud.gemini

import br.com.ademar.guri.domain.model.AssistantMode
import br.com.ademar.guri.domain.model.ChatMessage
import br.com.ademar.guri.domain.model.DeviceAction
import br.com.ademar.guri.domain.model.FallbackCause
import br.com.ademar.guri.domain.model.Role
import br.com.ademar.guri.domain.repository.ActionOrigin
import br.com.ademar.guri.domain.repository.CloudRequest
import br.com.ademar.guri.domain.repository.CloudResult
import br.com.ademar.guri.domain.repository.ConnectionTestResult
import br.com.ademar.guri.domain.testing.FakeDeviceActionExecutor
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException

class GeminiRestCloudLlmDataSourceTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val executor = FakeDeviceActionExecutor()
    private val sentBodies = mutableListOf<JsonObject>()

    private val request = CloudRequest(
        apiKey = "chave-secreta",
        systemInstruction = "Você é o Guri.",
        history = listOf(
            ChatMessage(role = Role.USER, text = "oi", timestampMillis = 1, mode = AssistantMode.ONLINE_CLOUD),
            ChatMessage(role = Role.ASSISTANT, text = "E aí!", timestampMillis = 2, mode = AssistantMode.ONLINE_CLOUD),
            ChatMessage(role = Role.USER, text = "liga a lanterna", timestampMillis = 3, mode = AssistantMode.ONLINE_CLOUD),
        ),
        tools = ToolDefinitions.all,
    )

    /** Responde em sequência os corpos dados (status 200) e registra cada pedido enviado. */
    private fun dataSource(vararg bodies: String): GeminiRestCloudLlmDataSource {
        val engine = MockEngine { data ->
            sentBodies += GeminiJson.parseToJsonElement(data.body.toByteArray().decodeToString()).jsonObject
            respond(bodies[sentBodies.size - 1], HttpStatusCode.OK, jsonHeaders)
        }
        return GeminiRestCloudLlmDataSource(createGeminiHttpClient(engine), executor, ToolCallMapper())
    }

    private fun textReply(text: String) =
        """{"candidates":[{"content":{"role":"model","parts":[{"text":"$text"}]},"finishReason":"STOP"}]}"""

    private fun callReply(vararg calls: String) =
        """{"candidates":[{"content":{"role":"model","parts":[${calls.joinToString(",") { """{"functionCall":$it}""" }}]}}]}"""

    private val flashlightCall = """{"name":"set_flashlight","args":{"on":true}}"""

    /**
     * MockEngine no dispatcher do teste: o `withTimeoutOrNull` de 15 s do teste de conexão
     * corre em tempo virtual e não dispara antes da resposta simulada.
     */
    private fun TestScope.testEngine(handler: MockRequestHandler): MockEngine =
        MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler(handler)
            },
        )

    private fun JsonObject.contents() = getValue("contents").jsonArray.map { it.jsonObject }

    @Test
    fun `plain text reply builds request and returns text without thought parts`() = runTest {
        val reply = """{"candidates":[{"content":{"role":"model","parts":[
            {"text":"pensando...","thought":true},{"text":"Tudo "},{"text":"certo!"}]}}]}"""
        val source = dataSource(reply)

        val result = source.generate(request)

        assertEquals(CloudResult.Success("Tudo certo!"), result)
        val body = sentBodies.single()
        assertEquals("Você é o Guri.", body["system_instruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(listOf("user", "model", "user"), body.contents().map { it["role"]!!.jsonPrimitive.content })
        assertEquals("liga a lanterna", body.contents()[2]["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val declarations = body["tools"]!!.jsonArray[0].jsonObject["functionDeclarations"]!!.jsonArray
        assertEquals(ToolDefinitions.all.size, declarations.size)
        assertEquals("AUTO", body["toolConfig"]!!.jsonObject["functionCallingConfig"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertTrue(executor.executions.isEmpty())
    }

    @Test
    fun `function call round trip preserves model content and thoughtSignature`() = runTest {
        val modelContent = """{"role":"model","parts":[{"functionCall":$flashlightCall,"thoughtSignature":"c2lnbmF0dXJh/+=="}],"extra":{"k":1}}"""
        val source = dataSource("""{"candidates":[{"content":$modelContent}]}""", textReply("Lanterna ligada, tchê."))

        val result = source.generate(request)

        assertEquals(CloudResult.Success("Lanterna ligada, tchê."), result)
        assertEquals(listOf(DeviceAction.SetFlashlight(true)), executor.executedActions)
        assertEquals(ActionOrigin.CLOUD, executor.executions.single().origin)
        val second = sentBodies[1].contents()
        assertEquals(5, second.size)
        assertEquals(GeminiJson.parseToJsonElement(modelContent), second[3])
        val response = second[4]
        assertEquals("user", response["role"]!!.jsonPrimitive.content)
        val fr = response["parts"]!!.jsonArray.single().jsonObject["functionResponse"]!!.jsonObject
        assertEquals("set_flashlight", fr["name"]!!.jsonPrimitive.content)
        assertTrue(fr["response"]!!.jsonObject["success"]!!.jsonPrimitive.boolean)
        assertEquals("Lanterna ligada.", fr["response"]!!.jsonObject["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun `unknown function is not executed and gets unsupported response`() = runTest {
        val source = dataSource(callReply("""{"name":"hack_phone","args":{}}"""), textReply("Não dá."))

        val result = source.generate(request)

        assertEquals(CloudResult.Success("Não dá."), result)
        assertTrue(executor.executions.isEmpty())
        val fr = sentBodies[1].contents().last()["parts"]!!.jsonArray.single().jsonObject["functionResponse"]!!.jsonObject
        assertEquals("hack_phone", fr["name"]!!.jsonPrimitive.content)
        assertFalse(fr["response"]!!.jsonObject["success"]!!.jsonPrimitive.boolean)
        assertEquals("A função \"hack_phone\" não é suportada.", fr["response"]!!.jsonObject["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun `sixth consecutive call returns ToolLoopLimitExceeded without executing it`() = runTest {
        val source = dataSource(*Array(6) { callReply(flashlightCall) })

        val result = source.generate(request)

        assertEquals(CloudResult.ToolLoopLimitExceeded, result)
        assertEquals(GeminiConfig.MAX_TOOL_CALLS, executor.executeCallCount)
        assertEquals(6, sentBodies.size)
    }

    @Test
    fun `parallel calls count toward the limit`() = runTest {
        val source = dataSource(
            callReply(flashlightCall, flashlightCall, flashlightCall),
            callReply(flashlightCall, flashlightCall, flashlightCall),
        )

        assertEquals(CloudResult.ToolLoopLimitExceeded, source.generate(request))
        assertEquals(5, executor.executeCallCount)
        val responses = sentBodies[1].contents().last()["parts"]!!.jsonArray
        assertEquals(3, responses.size)
    }

    @Test
    fun `http error maps to failure`() = runTest {
        val engine = MockEngine { respond("""{"error":{"code":503,"message":"x","status":"UNAVAILABLE"}}""", HttpStatusCode.ServiceUnavailable, jsonHeaders) }
        val source = GeminiRestCloudLlmDataSource(createGeminiHttpClient(engine), executor, ToolCallMapper())

        assertEquals(CloudResult.Failure(FallbackCause.HTTP_503), source.generate(request))
    }

    @ParameterizedTest
    @CsvSource("200,SUCCESS", "401,INVALID_KEY", "403,INVALID_KEY", "429,RATE_LIMITED", "500,SERVER_ERROR", "503,SERVER_ERROR", "404,SERVER_ERROR")
    fun `testConnection maps http outcomes`(status: Int, expected: ConnectionTestResult) = runTest {
        val body = if (status == 200) textReply("ok") else """{"error":{"code":$status,"message":"x","status":"X"}}"""
        val engine = testEngine { data ->
            assertEquals("k", data.headers[GeminiApi.API_KEY_HEADER])
            respond(body, HttpStatusCode.fromValue(status), jsonHeaders)
        }
        val source = GeminiRestCloudLlmDataSource(createGeminiHttpClient(engine), executor, ToolCallMapper())

        assertEquals(expected, source.testConnection(" k "))
    }

    @Test
    fun `testConnection maps network failure and blank key`() = runTest {
        var attempts = 0
        val engine = testEngine {
            attempts++
            throw IOException("sem rede")
        }
        val source = GeminiRestCloudLlmDataSource(createGeminiHttpClient(engine), executor, ToolCallMapper())

        assertEquals(ConnectionTestResult.NO_NETWORK, source.testConnection("k"))
        assertEquals(ConnectionTestResult.INVALID_KEY, source.testConnection("   "))
        assertEquals(1, attempts) // chave em branco não envia pedido
    }

    @Test
    fun `testConnection without answer in 15 s is NO_NETWORK`() = runTest {
        val engine = testEngine { awaitCancellation() }
        val source = GeminiRestCloudLlmDataSource(createGeminiHttpClient(engine), executor, ToolCallMapper())

        assertEquals(ConnectionTestResult.NO_NETWORK, source.testConnection("k"))
        assertEquals(GeminiRestCloudLlmDataSource.CONNECTION_TEST_TIMEOUT_MS, currentTime)
    }
}
