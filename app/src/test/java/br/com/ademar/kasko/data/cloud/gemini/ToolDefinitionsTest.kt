package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.ToolDto
import br.com.ademar.kasko.domain.testing.TestToolDefinitions
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolDefinitionsTest {

    @Test
    fun `there are 12 definitions with names and parameters matching the test fixture`() {
        assertEquals(12, ToolDefinitions.all.size)
        assertEquals(TestToolDefinitions.names, ToolDefinitions.names)
        TestToolDefinitions.all.forEach { expected ->
            val actual = ToolDefinitions.all.single { it.name == expected.name }
            assertEquals(expected.description, actual.description)
            assertEquals(
                expected.parameters.map { Triple(it.name, it.type, it.required) to it.enumValues },
                actual.parameters.map { Triple(it.name, it.type, it.required) to it.enumValues },
            )
        }
    }

    @Test
    fun `declarations without parameters omit the parameters field`() {
        val json = GeminiJson.encodeToString(ToolDto.serializer(), ToolDefinitions.tools.single())
        val decls = GeminiJson.parseToJsonElement(json).jsonObject["functionDeclarations"]!!.jsonArray
        assertEquals(12, decls.size)
        val battery = decls.single { it.jsonObject["name"]!!.jsonPrimitive.content == "get_battery_status" }.jsonObject
        assertFalse("parameters" in battery)
        assertEquals("Consulta o nível e o estado de carga da bateria.", battery["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun `set_alarm schema is an OpenAPI object with integer fields and required list`() {
        val params = ToolDefinitions.functionDeclarations.single { it.name == "set_alarm" }.parameters!!
        assertEquals("object", params["type"]!!.jsonPrimitive.content)
        val props = params["properties"]!!.jsonObject
        assertEquals("integer", props["hour"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("integer", props["minute"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("string", props["label"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(listOf("hour", "minute"), params["required"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `open_system_settings declares the screen enum and set_flashlight a boolean`() {
        val screen = ToolDefinitions.functionDeclarations.single { it.name == "open_system_settings" }
            .parameters!!["properties"]!!.jsonObject["screen"]!!.jsonObject
        assertEquals("string", screen["type"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("GENERAL", "DISPLAY", "SOUND", "BATTERY", "STORAGE", "APPS", "LOCATION"),
            screen["enum"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        val on = ToolDefinitions.functionDeclarations.single { it.name == "set_flashlight" }
            .parameters!!["properties"]!!.jsonObject["on"]!!.jsonObject
        assertEquals("boolean", on["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `make_call has no required list`() {
        val params = ToolDefinitions.functionDeclarations.single { it.name == "make_call" }.parameters!!
        assertNull(params["required"])
        assertTrue(params["properties"]!!.jsonObject.keys == setOf("contact_name", "phone_number"))
    }
}
