package br.com.ademar.kasko.data.cloud.gemini

import br.com.ademar.kasko.data.cloud.gemini.dto.FunctionDeclarationDto
import br.com.ademar.kasko.data.cloud.gemini.dto.ToolDto
import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.RegexOfflineIntentParser
import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.model.ToolDefinition
import br.com.ademar.kasko.domain.model.ToolParameter
import br.com.ademar.kasko.domain.model.ToolParameterType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * As 12 Tool_Definitions enviadas ao Gemini em `tools[0].functionDeclarations`
 * (Requisitos 5.3, 8.1). Os nomes coincidem com [br.com.ademar.kasko.domain.model.DeviceAction.toolName].
 */
object ToolDefinitions {
    const val OPEN_APP = "open_app"
    const val GET_BATTERY_STATUS = "get_battery_status"
    const val GET_NETWORK_STATUS = "get_network_status"
    const val GET_CURRENT_DATETIME = "get_current_datetime"
    const val SET_ALARM = "set_alarm"
    const val SET_TIMER = "set_timer"
    const val MAKE_CALL = "make_call"
    const val OPEN_WHATSAPP_CHAT = "open_whatsapp_chat"
    const val SET_FLASHLIGHT = "set_flashlight"
    const val OPEN_WIFI_PANEL = "open_wifi_panel"
    const val OPEN_BLUETOOTH_SETTINGS = "open_bluetooth_settings"
    const val OPEN_SYSTEM_SETTINGS = "open_system_settings"

    const val PARAM_APP_NAME = DeviceActionValidator.PARAM_APP_NAME
    const val PARAM_HOUR = DeviceActionValidator.PARAM_HOUR
    const val PARAM_MINUTE = DeviceActionValidator.PARAM_MINUTE
    const val PARAM_DURATION = DeviceActionValidator.PARAM_DURATION
    const val PARAM_LABEL = DeviceActionValidator.PARAM_LABEL
    const val PARAM_CONTACT_NAME = DeviceActionValidator.PARAM_CONTACT
    const val PARAM_PHONE_NUMBER = "phone_number"
    const val PARAM_ON = RegexOfflineIntentParser.PARAM_ON
    const val PARAM_SCREEN = "screen"

    private const val LABEL_DESCRIPTION = "Rótulo opcional, até 100 caracteres"

    private val contactParameters = listOf(
        ToolParameter(PARAM_CONTACT_NAME, ToolParameterType.STRING, "Nome do contato na agenda"),
        ToolParameter(PARAM_PHONE_NUMBER, ToolParameterType.STRING, "Número de telefone"),
    )

    val all: List<ToolDefinition> = listOf(
        ToolDefinition(
            OPEN_APP, "Abre um aplicativo instalado pelo nome.",
            listOf(ToolParameter(PARAM_APP_NAME, ToolParameterType.STRING, "Nome do app, ex.: Spotify", required = true)),
        ),
        ToolDefinition(GET_BATTERY_STATUS, "Consulta o nível e o estado de carga da bateria."),
        ToolDefinition(GET_NETWORK_STATUS, "Consulta o tipo de conexão e se a internet está validada."),
        ToolDefinition(GET_CURRENT_DATETIME, "Consulta a data e a hora atuais do dispositivo."),
        ToolDefinition(
            SET_ALARM, "Cria um alarme no app de relógio.",
            listOf(
                ToolParameter(PARAM_HOUR, ToolParameterType.INTEGER, "Hora 0-23", required = true),
                ToolParameter(PARAM_MINUTE, ToolParameterType.INTEGER, "Minuto 0-59", required = true),
                ToolParameter(PARAM_LABEL, ToolParameterType.STRING, LABEL_DESCRIPTION),
            ),
        ),
        ToolDefinition(
            SET_TIMER, "Cria um timer.",
            listOf(
                ToolParameter(PARAM_DURATION, ToolParameterType.INTEGER, "Duração em segundos, 1-86400", required = true),
                ToolParameter(PARAM_LABEL, ToolParameterType.STRING, LABEL_DESCRIPTION),
            ),
        ),
        ToolDefinition(MAKE_CALL, "Liga para um contato ou número; o usuário confirma antes.", contactParameters),
        ToolDefinition(OPEN_WHATSAPP_CHAT, "Abre a conversa do WhatsApp com um contato ou número.", contactParameters),
        ToolDefinition(
            SET_FLASHLIGHT, "Liga ou desliga a lanterna.",
            listOf(ToolParameter(PARAM_ON, ToolParameterType.BOOLEAN, "true para ligar, false para desligar", required = true)),
        ),
        ToolDefinition(OPEN_WIFI_PANEL, "Abre o painel de Wi-Fi do sistema."),
        ToolDefinition(OPEN_BLUETOOTH_SETTINGS, "Abre as configurações de Bluetooth."),
        ToolDefinition(
            OPEN_SYSTEM_SETTINGS, "Abre uma tela de configurações do sistema.",
            listOf(
                ToolParameter(
                    PARAM_SCREEN, ToolParameterType.STRING, "Tela de configurações",
                    required = true, enumValues = SettingsScreen.entries.map { it.name },
                ),
            ),
        ),
    )

    val names: Set<String> = all.mapTo(linkedSetOf()) { it.name }

    /** Declarações no formato do Gemini, na mesma ordem de [all]. */
    val functionDeclarations: List<FunctionDeclarationDto> by lazy { all.map(::toFunctionDeclaration) }

    /** Valor de `tools` do pedido `generateContent`. */
    val tools: List<ToolDto> by lazy { listOf(ToolDto(functionDeclarations)) }

    /**
     * Converte para [FunctionDeclarationDto] com esquema OpenAPI em `parameters`.
     * Funções sem parâmetros omitem `parameters` (nulo), evitando objeto vazio.
     */
    fun toFunctionDeclaration(definition: ToolDefinition): FunctionDeclarationDto =
        FunctionDeclarationDto(
            name = definition.name,
            description = definition.description,
            parameters = definition.parameters.takeIf { it.isNotEmpty() }?.let(::schemaOf),
        )

    private fun schemaOf(parameters: List<ToolParameter>): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            parameters.forEach { parameter -> put(parameter.name, propertySchema(parameter)) }
        }
        val required = parameters.filter { it.required }.map { it.name }
        if (required.isNotEmpty()) put("required", JsonArray(required.map(::JsonPrimitive)))
    }

    private fun propertySchema(parameter: ToolParameter): JsonObject = buildJsonObject {
        put("type", parameter.type.schemaType())
        parameter.description?.let { put("description", it) }
        if (parameter.enumValues.isNotEmpty()) put("enum", JsonArray(parameter.enumValues.map(::JsonPrimitive)))
    }

    private fun ToolParameterType.schemaType(): String = when (this) {
        ToolParameterType.STRING -> "string"
        ToolParameterType.INTEGER -> "integer"
        ToolParameterType.BOOLEAN -> "boolean"
    }
}
