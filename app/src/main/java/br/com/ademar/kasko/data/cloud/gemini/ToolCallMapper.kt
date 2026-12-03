package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_APP_NAME
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_CONTACT_NAME
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_DURATION
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_HOUR
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_LABEL
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_MINUTE
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_ON
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_PHONE_NUMBER
import br.com.ademar.kasko.data.cloud.gemini.ToolDefinitions.PARAM_SCREEN
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import javax.inject.Inject

/**
 * Converte um `functionCall` do Gemini em [DeviceAction] (Requisitos 5.4, 5.8).
 *
 * Retorna `null` quando o nome não está nas [ToolDefinitions], quando um parâmetro
 * obrigatório falta ou quando algum argumento tem tipo errado. Limites (hora 0-23,
 * duração 1-86400, rótulo até 100) não são checados aqui: o executor aplica o
 * `DeviceActionValidator`. Argumentos extras são ignorados.
 */
class ToolCallMapper @Inject constructor() {

    fun toAction(name: String, args: JsonObject): DeviceAction? = try {
        map(name, Args(args))
    } catch (_: WrongArgument) {
        null
    }

    private fun map(name: String, args: Args): DeviceAction? = when (name) {
        ToolDefinitions.OPEN_APP -> DeviceAction.OpenApp(args.requiredString(PARAM_APP_NAME))
        ToolDefinitions.GET_BATTERY_STATUS -> DeviceAction.GetBatteryStatus
        ToolDefinitions.GET_NETWORK_STATUS -> DeviceAction.GetNetworkStatus
        ToolDefinitions.GET_CURRENT_DATETIME -> DeviceAction.GetCurrentDateTime
        ToolDefinitions.SET_ALARM -> DeviceAction.SetAlarm(
            hour = args.requiredInt(PARAM_HOUR),
            minute = args.requiredInt(PARAM_MINUTE),
            label = args.optionalString(PARAM_LABEL),
        )
        ToolDefinitions.SET_TIMER -> DeviceAction.SetTimer(
            durationSeconds = args.requiredInt(PARAM_DURATION),
            label = args.optionalString(PARAM_LABEL),
        )
        ToolDefinitions.MAKE_CALL -> DeviceAction.MakeCall(
            contactName = args.optionalString(PARAM_CONTACT_NAME),
            phoneNumber = args.optionalString(PARAM_PHONE_NUMBER),
        )
        ToolDefinitions.OPEN_WHATSAPP_CHAT -> DeviceAction.OpenWhatsAppChat(
            contactName = args.optionalString(PARAM_CONTACT_NAME),
            phoneNumber = args.optionalString(PARAM_PHONE_NUMBER),
        )
        ToolDefinitions.SET_FLASHLIGHT -> DeviceAction.SetFlashlight(args.requiredBoolean(PARAM_ON))
        ToolDefinitions.OPEN_WIFI_PANEL -> DeviceAction.OpenWifiPanel
        ToolDefinitions.OPEN_BLUETOOTH_SETTINGS -> DeviceAction.OpenBluetoothSettings
        ToolDefinitions.OPEN_SYSTEM_SETTINGS -> DeviceAction.OpenSystemSettings(args.requiredScreen(PARAM_SCREEN))
        else -> null
    }

    /** Sinal interno de argumento ausente ou com tipo errado; nunca escapa de [toAction]. */
    private object WrongArgument : RuntimeException() {
        private fun readResolve(): Any = WrongArgument
        override fun fillInStackTrace(): Throwable = this
    }

    private class Args(private val json: JsonObject) {
        /** Primitivo presente e não nulo; `null` se ausente ou JSON null; erro se objeto/array. */
        private fun primitive(key: String): JsonPrimitive? = when (val element: JsonElement? = json[key]) {
            null, JsonNull -> null
            is JsonPrimitive -> element
            else -> throw WrongArgument
        }

        fun optionalString(key: String): String? {
            val value = primitive(key) ?: return null
            if (!value.isString) throw WrongArgument
            return value.content
        }

        fun requiredString(key: String): String = optionalString(key) ?: throw WrongArgument

        /** Aceita números JSON inteiros, inclusive `7.0`; rejeita strings, booleanos e frações. */
        fun requiredInt(key: String): Int {
            val value = primitive(key) ?: throw WrongArgument
            if (value.isString) throw WrongArgument
            val number = value.content.toBigDecimalOrNull() ?: throw WrongArgument
            return try {
                number.intValueExact() // `7.0` passa; `7.5` ou fora da faixa de Int lança.
            } catch (_: ArithmeticException) {
                throw WrongArgument
            }
        }

        fun requiredBoolean(key: String): Boolean {
            val value = primitive(key) ?: throw WrongArgument
            if (value.isString) throw WrongArgument
            return value.booleanOrNull ?: throw WrongArgument
        }

        fun requiredScreen(key: String): SettingsScreen {
            val raw = requiredString(key)
            return SettingsScreen.entries.firstOrNull { it.name == raw } ?: throw WrongArgument
        }
    }
}
