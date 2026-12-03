package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.testing.arb.arbDeviceAction
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ToolCallMapperTest {

    private val mapper = ToolCallMapper()
    private val empty = JsonObject(emptyMap())

    /** Codifica a ação como o Gemini mandaria em `functionCall.args`. */
    private fun argsOf(action: DeviceAction): JsonObject = buildJsonObject {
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

    /**
     * Ida e volta: qualquer ação (dentro ou fora dos limites) codificada como args volta igual.
     * **Validates: Requirements 5.4, 8.1**
     */
    @Test
    fun `round trip for every action`() = runTest {
        checkAll(500, arbDeviceAction()) { action ->
            assertEquals(action, mapper.toAction(action.toolName, argsOf(action)))
        }
    }

    @Test
    fun `round trip examples for each of the 12 actions`() {
        val actions = listOf(
            DeviceAction.OpenApp("Spotify"),
            DeviceAction.GetBatteryStatus,
            DeviceAction.GetNetworkStatus,
            DeviceAction.GetCurrentDateTime,
            DeviceAction.SetAlarm(7, 30, "Acordar"),
            DeviceAction.SetTimer(300),
            DeviceAction.MakeCall(contactName = "Maria"),
            DeviceAction.OpenWhatsAppChat(phoneNumber = "+55 11 91234-5678"),
            DeviceAction.SetFlashlight(true),
            DeviceAction.OpenWifiPanel,
            DeviceAction.OpenBluetoothSettings,
            DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY),
        )
        assertEquals(ToolDefinitions.names, actions.mapTo(linkedSetOf()) { it.toolName })
        actions.forEach { assertEquals(it, mapper.toAction(it.toolName, argsOf(it))) }
    }

    @Test
    fun `unknown name returns null`() {
        assertNull(mapper.toAction("delete_everything", empty))
        assertNull(mapper.toAction("", empty))
        assertNull(mapper.toAction("OPEN_APP", buildJsonObject { put("app_name", "Spotify") }))
    }

    @Test
    fun `integers given as whole JSON numbers are accepted`() {
        val args = buildJsonObject { put("hour", 7.0); put("minute", 0) }
        assertEquals(DeviceAction.SetAlarm(7, 0), mapper.toAction("set_alarm", args))
    }

    @Test
    fun `out of range integers are mapped without validation`() {
        val args = buildJsonObject { put("hour", 25); put("minute", -1) }
        assertEquals(DeviceAction.SetAlarm(25, -1), mapper.toAction("set_alarm", args))
    }

    @Test
    fun `wrong argument types return null`() {
        val cases = listOf(
            "set_alarm" to buildJsonObject { put("hour", "7"); put("minute", 0) },
            "set_alarm" to buildJsonObject { put("hour", 7.5); put("minute", 0) },
            "set_alarm" to buildJsonObject { put("hour", true); put("minute", 0) },
            "set_alarm" to buildJsonObject { put("hour", 7); put("minute", 0); put("label", 3) },
            "set_alarm" to buildJsonObject { put("hour", 7) },
            "set_timer" to buildJsonObject { put("duration_seconds", 10_000_000_000L) },
            "set_timer" to buildJsonObject { putJsonObject("duration_seconds") { put("v", 1) } },
            "open_app" to buildJsonObject { put("app_name", 42) },
            "open_app" to empty,
            "make_call" to buildJsonObject { put("phone_number", 11999999999L) },
            "open_whatsapp_chat" to buildJsonObject { put("contact_name", buildJsonArray { }) },
            "set_flashlight" to buildJsonObject { put("on", "true") },
            "set_flashlight" to buildJsonObject { put("on", 1) },
            "set_flashlight" to empty,
            "open_system_settings" to buildJsonObject { put("screen", "WIFI") },
            "open_system_settings" to buildJsonObject { put("screen", "battery") },
            "open_system_settings" to buildJsonObject { put("screen", 3) },
        )
        cases.forEach { (name, args) -> assertNull(mapper.toAction(name, args), "$name $args") }
    }

    @Test
    fun `null or absent optional arguments map to null fields`() {
        val args = buildJsonObject { put("contact_name", JsonNull); put("phone_number", "123") }
        assertEquals(DeviceAction.MakeCall(phoneNumber = "123"), mapper.toAction("make_call", args))
        assertEquals(DeviceAction.MakeCall(), mapper.toAction("make_call", empty))
        assertEquals(DeviceAction.SetTimer(60), mapper.toAction("set_timer", buildJsonObject { put("duration_seconds", 60) }))
    }

    @Test
    fun `extra arguments are ignored`() {
        val args = buildJsonObject { put("extra", "x") }
        assertEquals(DeviceAction.GetBatteryStatus, mapper.toAction("get_battery_status", args))
    }
}
