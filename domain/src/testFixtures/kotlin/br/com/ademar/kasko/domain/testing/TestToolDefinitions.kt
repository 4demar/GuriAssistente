package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.model.ToolDefinition
import br.com.ademar.kasko.domain.model.ToolParameter
import br.com.ademar.kasko.domain.model.ToolParameterType.BOOLEAN
import br.com.ademar.kasko.domain.model.ToolParameterType.INTEGER
import br.com.ademar.kasko.domain.model.ToolParameterType.STRING

/** As 12 Tool_Definitions do design, uma por Device_Action, para uso em testes. */
object TestToolDefinitions {
    val all: List<ToolDefinition> = listOf(
        ToolDefinition("open_app", "Abre um aplicativo instalado pelo nome.", listOf(ToolParameter("app_name", STRING, required = true))),
        ToolDefinition("get_battery_status", "Consulta o nível e o estado de carga da bateria."),
        ToolDefinition("get_network_status", "Consulta o tipo de conexão e se a internet está validada."),
        ToolDefinition("get_current_datetime", "Consulta a data e a hora atuais do dispositivo."),
        ToolDefinition(
            "set_alarm", "Cria um alarme no app de relógio.",
            listOf(
                ToolParameter("hour", INTEGER, required = true),
                ToolParameter("minute", INTEGER, required = true),
                ToolParameter("label", STRING),
            ),
        ),
        ToolDefinition(
            "set_timer", "Cria um timer.",
            listOf(ToolParameter("duration_seconds", INTEGER, required = true), ToolParameter("label", STRING)),
        ),
        ToolDefinition(
            "make_call", "Liga para um contato ou número; o usuário confirma antes.",
            listOf(ToolParameter("contact_name", STRING), ToolParameter("phone_number", STRING)),
        ),
        ToolDefinition(
            "open_whatsapp_chat", "Abre a conversa do WhatsApp com um contato ou número.",
            listOf(ToolParameter("contact_name", STRING), ToolParameter("phone_number", STRING)),
        ),
        ToolDefinition("set_flashlight", "Liga ou desliga a lanterna.", listOf(ToolParameter("on", BOOLEAN, required = true))),
        ToolDefinition("open_wifi_panel", "Abre o painel de Wi-Fi do sistema."),
        ToolDefinition("open_bluetooth_settings", "Abre as configurações de Bluetooth."),
        ToolDefinition(
            "open_system_settings", "Abre uma tela de configurações do sistema.",
            listOf(ToolParameter("screen", STRING, required = true, enumValues = SettingsScreen.entries.map { it.name })),
        ),
    )

    val names: Set<String> = all.mapTo(linkedSetOf()) { it.name }
}
