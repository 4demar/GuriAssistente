package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.CandidateDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ContentDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ErrorEnvelope
import br.com.ademar.kasko.data.cloud.gemini.dto.FunctionDeclarationDto
import br.com.ademar.kasko.data.cloud.gemini.dto.FunctionResponseDto
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentRequest
import br.com.ademar.kasko.data.cloud.gemini.dto.GenerateContentResponse
import br.com.ademar.kasko.data.cloud.gemini.dto.PartDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ToolDto
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeminiDtosTest {

    @Test
    fun `config constants match the spec`() {
        assertEquals("gemini-2.5-flash", GeminiConfig.MODEL_ID)
        assertEquals("https://generativelanguage.googleapis.com/v1beta", GeminiConfig.BASE_URL)
        assertEquals(5_000L, GeminiConfig.CLOUD_TIMEOUT_MS)
        assertEquals(0, GeminiConfig.THINKING_BUDGET)
        assertEquals(5, GeminiConfig.MAX_TOOL_CALLS)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            GeminiConfig.GENERATE_CONTENT_URL,
        )
    }

    @Test
    fun `request serializes with v1beta field names and defaults`() {
        val request = GenerateContentRequest(
            systemInstruction = ContentDto(parts = listOf(PartDto(text = "persona"))),
            contents = listOf(
                ContentDto(ContentDto.ROLE_USER, listOf(PartDto(text = "oi"))).toJsonObject(),
                ContentDto(
                    ContentDto.ROLE_USER,
                    listOf(
                        PartDto(
                            functionResponse = FunctionResponseDto(
                                name = "toggle_flashlight",
                                response = buildJsonObject {
                                    put("success", true)
                                    put("description", "ok")
                                },
                            ),
                        ),
                    ),
                ).toJsonObject(),
            ),
            tools = listOf(
                ToolDto(
                    listOf(
                        FunctionDeclarationDto("get_battery_level", "Nível da bateria"),
                        FunctionDeclarationDto(
                            "set_volume",
                            "Volume",
                            parameters = buildJsonObject { put("type", "object") },
                        ),
                    ),
                ),
            ),
        )

        val json = GeminiJson.encodeToJsonElement(GenerateContentRequest.serializer(), request).jsonObject

        assertEquals(
            setOf("system_instruction", "contents", "tools", "toolConfig", "generationConfig"),
            json.keys,
        )
        val system = json.getValue("system_instruction").jsonObject
        assertFalse("role" in system, "null role must be omitted")
        assertEquals("persona", system["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)

        val firstPart = json["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[0].jsonObject
        assertEquals(setOf("text"), firstPart.keys, "null fields must be omitted")
        val fr = json["contents"]!!.jsonArray[1].jsonObject["parts"]!!.jsonArray[0].jsonObject["functionResponse"]!!
        assertEquals("toggle_flashlight", fr.jsonObject["name"]!!.jsonPrimitive.content)

        val declarations = json["tools"]!!.jsonArray[0].jsonObject["functionDeclarations"]!!.jsonArray
        assertFalse("parameters" in declarations[0].jsonObject)
        assertTrue("parameters" in declarations[1].jsonObject)

        val mode = json["toolConfig"]!!.jsonObject["functionCallingConfig"]!!.jsonObject["mode"]!!
        assertEquals("AUTO", mode.jsonPrimitive.content)
        val budget = json["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject["thinkingBudget"]!!
        assertEquals(0, budget.jsonPrimitive.int)
    }

    @Test
    fun `response with text, functionCall, thoughtSignature and unknown fields deserializes`() {
        val response = GeminiJson.decodeFromString(GenerateContentResponse.serializer(), RECORDED_RESPONSE)

        assertEquals(1, response.candidates.size)
        val candidate: CandidateDto = response.candidates[0]
        assertEquals("STOP", candidate.finishReason)

        val content = candidate.parsedContent()!!
        assertEquals("model", content.role)
        assertEquals(3, content.parts.size)

        val thoughtPart = content.parts[0]
        assertEquals(true, thoughtPart.thought)
        assertEquals("pensando", thoughtPart.text)

        val callPart = content.parts[1]
        assertEquals("set_volume", callPart.functionCall!!.name)
        assertEquals(JsonPrimitive(50), callPart.functionCall!!.args["level"])
        assertEquals("c2lnbmF0dXJl", callPart.thoughtSignature)

        assertEquals("Pronto.", content.parts[2].text)
        assertNull(content.parts[2].functionCall)
    }

    @Test
    fun `raw model content is kept unchanged for re-sending`() {
        val response = GeminiJson.decodeFromString(GenerateContentResponse.serializer(), RECORDED_RESPONSE)
        val raw: JsonObject = response.candidates[0].content!!

        val callPart = raw["parts"]!!.jsonArray[1].jsonObject
        assertEquals("c2lnbmF0dXJl", callPart["thoughtSignature"]!!.jsonPrimitive.content)
        assertTrue("futureField" in callPart, "unknown part fields must survive in raw content")

        val request = GenerateContentRequest(
            systemInstruction = ContentDto(parts = listOf(PartDto(text = "persona"))),
            contents = listOf(raw),
        )
        val encoded = GeminiJson.encodeToJsonElement(GenerateContentRequest.serializer(), request).jsonObject
        assertEquals(raw, encoded["contents"]!!.jsonArray[0])
    }

    @Test
    fun `function call without args defaults to empty object`() {
        val body = """
            {"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"get_battery_level"}}]}}]}
        """.trimIndent()
        val part = GeminiJson.decodeFromString(GenerateContentResponse.serializer(), body)
            .candidates[0].parsedContent()!!.parts[0]
        assertEquals("get_battery_level", part.functionCall!!.name)
        assertTrue(part.functionCall!!.args.isEmpty())
    }

    @Test
    fun `empty response and error envelope deserialize`() {
        assertTrue(GeminiJson.decodeFromString(GenerateContentResponse.serializer(), "{}").candidates.isEmpty())

        val error = GeminiJson.decodeFromString(
            ErrorEnvelope.serializer(),
            """{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""",
        ).error
        assertEquals(400, error.code)
        assertEquals("INVALID_ARGUMENT", error.status)
    }

    private companion object {
        val RECORDED_RESPONSE = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      { "text": "pensando", "thought": true },
                      {
                        "functionCall": { "name": "set_volume", "args": { "level": 50 } },
                        "thoughtSignature": "c2lnbmF0dXJl",
                        "futureField": { "x": 1 }
                      },
                      { "text": "Pronto." }
                    ]
                  },
                  "finishReason": "STOP",
                  "index": 0,
                  "safetyRatings": []
                }
              ],
              "usageMetadata": { "promptTokenCount": 10, "candidatesTokenCount": 5 },
              "modelVersion": "gemini-2.5-flash",
              "responseId": "abc"
            }
        """.trimIndent()
    }
}
