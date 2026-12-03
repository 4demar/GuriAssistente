package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.testing.FakeDeviceActionExecutor
import br.com.ademar.kasko.domain.testing.arb.arbDeviceAction
import br.com.ademar.kasko.domain.testing.arb.arbPlainSentence
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.orNull
import io.kotest.property.checkAll
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GeminiFunctionCallingLoopPropertyTest {

    /** Uma chamada simulada do modelo e a resposta que o laço deve devolver para ela. */
    private sealed interface SimCall {
        val name: String
        val args: JsonObject

        /** Nome conhecido com argumentos que o [ToolCallMapper] aceita; deve chegar ao executor igual. */
        data class Known(val action: DeviceAction) : SimCall {
            override val name: String get() = action.toolName
            override val args: JsonObject get() = argsOf(action)
        }

        /** Nome conhecido com argumentos de tipo errado: "parâmetro inválido", sem execução. */
        data class BadArgs(override val name: String, override val args: JsonObject) : SimCall

        /** Nome fora das Tool_Definitions: "função não suportada", sem execução. */
        data class Unknown(override val name: String) : SimCall {
            override val args: JsonObject get() = buildJsonObject { put("x", 1) }
        }
    }

    private data class Round(val calls: List<SimCall>, val thoughtText: Boolean, val signature: Boolean, val extraField: Boolean)

    private data class Scenario(val rounds: List<Round>, val finalText: String?)

    private val arbBadArgs: Arb<SimCall> = Arb.element(
        SimCall.BadArgs("set_flashlight", buildJsonObject { put("on", "true") }),
        SimCall.BadArgs("open_app", JsonObject(emptyMap())),
        SimCall.BadArgs("set_alarm", buildJsonObject { put("hour", "7"); put("minute", 0) }),
        SimCall.BadArgs("set_timer", buildJsonObject { put("duration_seconds", 7.5) }),
        SimCall.BadArgs("open_system_settings", buildJsonObject { put("screen", "WIFI") }),
    )

    private val arbUnknown: Arb<SimCall> =
        Arb.element("hack_phone", "delete_everything", "OPEN_APP", "send_sms", "open_app_v2").map { SimCall.Unknown(it) }

    private val arbCall: Arb<SimCall> = Arb.choice(
        arbDeviceAction().map { SimCall.Known(it) },
        arbDeviceAction().map { SimCall.Known(it) },
        arbBadArgs,
        arbUnknown,
    )

    private val arbScenario: Arb<Scenario> = arbitrary {
        val rounds = Arb.list(
            arbitrary { Round(Arb.list(arbCall, 1..3).bind(), Arb.boolean().bind(), Arb.boolean().bind(), Arb.boolean().bind()) },
            0..8,
        ).bind()
        Scenario(rounds, arbPlainSentence().orNull(0.2).bind())
    }

    private val request = CloudRequest(
        apiKey = "chave-secreta",
        systemInstruction = "Você é o Kasko.",
        history = listOf(
            ChatMessage(role = Role.USER, text = "oi", timestampMillis = 1, mode = AssistantMode.ONLINE_CLOUD),
            ChatMessage(role = Role.ASSISTANT, text = "E aí!", timestampMillis = 2, mode = AssistantMode.ONLINE_CLOUD),
            ChatMessage(role = Role.USER, text = "faz umas coisas", timestampMillis = 3, mode = AssistantMode.ONLINE_CLOUD),
        ),
        tools = ToolDefinitions.all,
    )

    private fun modelContent(round: Round): JsonObject = buildJsonObject {
        put("role", "model")
        putJsonArray("parts") {
            if (round.thoughtText) addJsonObject { put("text", "pensando..."); put("thought", true) }
            round.calls.forEachIndexed { i, call ->
                addJsonObject {
                    putJsonObject("functionCall") {
                        put("name", call.name)
                        put("args", call.args)
                    }
                    if (round.signature) put("thoughtSignature", "c2ln-$i/+==")
                }
            }
        }
        if (round.extraField) putJsonObject("extra") { put("k", 1) }
    }

    private fun reply(content: JsonObject?): String = buildJsonObject {
        put("candidates", buildJsonArray { if (content != null) addJsonObject { put("content", content) } })
    }.toString()

    private fun finalReply(text: String?): String =
        if (text == null) reply(null)
        else reply(buildJsonObject {
            put("role", "model")
            putJsonArray("parts") { addJsonObject { put("text", text) } }
        })

    /** Resposta esperada para a chamada (mesmo resultado que o executor simulado daria). */
    private fun expectedResponse(call: SimCall): Pair<Boolean, String> = when (call) {
        is SimCall.Known -> FakeDeviceActionExecutor.defaultResult(call.action).let { it.success to it.description }
        is SimCall.BadArgs -> false to "Um parâmetro da ação é inválido."
        is SimCall.Unknown -> false to "A função \"${call.name}\" não é suportada."
    }

    private fun JsonObject.contents() = getValue("contents").jsonArray.map { it.jsonObject }

    // Feature: kasko-hybrid-assistant, Property 22: Laço de Function Calling limitado e nomes desconhecidos não executados
    /**
     * Para qualquer sequência simulada de respostas com chamadas de função (nomes conhecidos e
     * desconhecidos), o executor só é chamado para nomes das Tool_Definitions, nunca mais de 5
     * vezes; cada desconhecida recebe "função não suportada"; a 6ª chamada gera
     * `ToolLoopLimitExceeded`; nomes e argumentos conhecidos chegam ao executor sem alteração.
     *
     * **Validates: Requirements 5.4, 5.8, 5.9**
     */
    @Test
    fun `function calling loop is bounded and never executes unknown names`(): Unit = runTest {
        checkAll(200, arbScenario) { scenario ->
            val rawContents = scenario.rounds.map(::modelContent)
            val served = rawContents.map(::reply) + finalReply(scenario.finalText)
            val sent = mutableListOf<JsonObject>()
            val engine = MockEngine { data ->
                sent += GeminiJson.parseToJsonElement(data.body.toByteArray().decodeToString()).jsonObject
                respond(served[sent.size - 1], HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val executor = FakeDeviceActionExecutor()
            val client = createGeminiHttpClient(engine)

            val result = try {
                GeminiRestCloudLlmDataSource(client, executor, ToolCallMapper()).generate(request)
            } finally {
                client.close()
            }

            val allCalls = scenario.rounds.flatMap { it.calls }
            val limit = GeminiConfig.MAX_TOOL_CALLS
            val handled = allCalls.take(limit)

            // Resultado: ToolLoopLimitExceeded se e somente se houver mais de 5 chamadas.
            val expectedResult =
                if (allCalls.size > limit) CloudResult.ToolLoopLimitExceeded
                else CloudResult.Success(scenario.finalText ?: "")
            assertEquals(expectedResult, result)

            // Executor: só as chamadas conhecidas e mapeáveis entre as 5 primeiras, em ordem, sem alteração.
            assertEquals(handled.filterIsInstance<SimCall.Known>().map { it.action }, executor.executedActions)
            assertEquals(true, executor.executions.all { it.origin == ActionOrigin.CLOUD })

            // Número de pedidos: até a rodada que contém a 6ª chamada, ou todas as rodadas + resposta final.
            val expectedRequests = if (allCalls.size > limit) {
                var total = 0
                scenario.rounds.indexOfFirst { total += it.calls.size; total > limit } + 1
            } else {
                scenario.rounds.size + 1
            }
            assertEquals(expectedRequests, sent.size)

            // Cada pedido reenvia o histórico, os contents brutos do modelo e uma functionResponse por chamada.
            sent.forEachIndexed { k, body ->
                val contents = body.contents()
                assertEquals(request.history.size + 2 * k, contents.size)
                for (j in 0 until k) {
                    val expectedRaw: JsonElement = GeminiJson.parseToJsonElement(rawContents[j].toString())
                    assertEquals(expectedRaw, contents[request.history.size + 2 * j], "pedido $k, rodada $j")
                    val answer = contents[request.history.size + 2 * j + 1]
                    assertEquals("user", answer.getValue("role").jsonPrimitive.content)
                    val parts = answer.getValue("parts").jsonArray.map { it.jsonObject.getValue("functionResponse").jsonObject }
                    val calls = scenario.rounds[j].calls
                    assertEquals(calls.map { it.name }, parts.map { it.getValue("name").jsonPrimitive.content })
                    val responses = parts.map {
                        val r = it.getValue("response").jsonObject
                        r.getValue("success").jsonPrimitive.boolean to r.getValue("description").jsonPrimitive.content
                    }
                    assertEquals(calls.map(::expectedResponse), responses, "pedido $k, rodada $j")
                }
            }
        }
    }

    private companion object {
        /** Codifica a ação como o Gemini mandaria em `functionCall.args`. */
        fun argsOf(action: DeviceAction): JsonObject = buildJsonObject {
            when (action) {
                is DeviceAction.OpenApp -> put("app_name", action.appName)
                is DeviceAction.SetAlarm -> {
                    put("hour", action.hour); put("minute", action.minute); action.label?.let { put("label", it) }
                }
                is DeviceAction.SetTimer -> {
                    put("duration_seconds", action.durationSeconds); action.label?.let { put("label", it) }
                }
                is DeviceAction.MakeCall -> {
                    action.contactName?.let { put("contact_name", it) }; action.phoneNumber?.let { put("phone_number", it) }
                }
                is DeviceAction.OpenWhatsAppChat -> {
                    action.contactName?.let { put("contact_name", it) }; action.phoneNumber?.let { put("phone_number", it) }
                }
                is DeviceAction.SetFlashlight -> put("on", action.on)
                is DeviceAction.OpenSystemSettings -> put("screen", action.screen.name)
                DeviceAction.GetBatteryStatus, DeviceAction.GetNetworkStatus, DeviceAction.GetCurrentDateTime,
                DeviceAction.OpenWifiPanel, DeviceAction.OpenBluetoothSettings -> Unit
            }
        }
    }
}
