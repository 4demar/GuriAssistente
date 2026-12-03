package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDateTime

class RegexOfflineIntentParserTest {

    private val parser = RegexOfflineIntentParser()
    private val now = LocalDateTime.of(2025, 3, 10, 14, 50)

    private fun parse(text: String) = parser.parse(text, now)
    private fun action(a: DeviceAction) = ParseResult.Action(a)

    @ParameterizedTest(name = "\"{0}\" -> {1}:{2}")
    @CsvSource(
        delimiter = '|',
        value = [
            "me acorda às 7 e meia | 7 | 30",
            "Cria um alarme às 18h30 | 18 | 30",
            "CRIA UM ALARME AS 18H30 | 18 | 30",
            "despertador para 06:45 | 6 | 45",
            "alarme às sete e meia da noite | 19 | 30",
            "alarme ao meio-dia | 12 | 0",
        ],
    )
    fun `alarme com horario`(text: String, hour: Int, minute: Int) {
        assertEquals(action(DeviceAction.SetAlarm(hour, minute)), parse(text))
    }

    @Test
    fun `alarme relativo usa o momento do pedido`() {
        assertEquals(action(DeviceAction.SetAlarm(16, 20)), parse("coloca um alarme daqui a 1 hora e meia"))
    }

    @Test
    fun `alarme fora do intervalo e sem horario`() {
        assertEquals(ParseResult.InvalidParameter("set_alarm", "hour", InvalidReason.OUT_OF_RANGE), parse("alarme às 25h"))
        assertEquals(ParseResult.InvalidParameter("set_alarm", "minute", InvalidReason.OUT_OF_RANGE), parse("alarme às 7:60"))
        assertEquals(ParseResult.InvalidParameter("set_alarm", "hour", InvalidReason.MISSING), parse("cria um alarme"))
    }

    @ParameterizedTest(name = "\"{0}\" -> {1} s")
    @CsvSource(
        delimiter = '|',
        value = [
            "daqui a 10 minutos | 600",
            "timer de 1 hora e 15 | 4500",
            "liga o cronômetro de 30 segundos | 30",
            "temporizador de meia hora | 1800",
            "me avisa em 5 minutos | 300",
        ],
    )
    fun `timer com duracao`(text: String, seconds: Int) {
        assertEquals(action(DeviceAction.SetTimer(seconds)), parse(text))
    }

    @Test
    fun `timer fora do intervalo e sem duracao`() {
        assertEquals(
            ParseResult.InvalidParameter("set_timer", "duration_seconds", InvalidReason.OUT_OF_RANGE),
            parse("timer de 25 horas"),
        )
        assertEquals(
            ParseResult.InvalidParameter("set_timer", "duration_seconds", InvalidReason.MISSING),
            parse("liga um timer"),
        )
    }

    @Test
    fun `ligacao por nome, numero e sem contato`() {
        assertEquals(action(DeviceAction.MakeCall(contactName = "mae")), parse("Liga pra mãe"))
        assertEquals(action(DeviceAction.MakeCall(contactName = "joao silva")), parse("liga para o João Silva, por favor"))
        assertEquals(action(DeviceAction.MakeCall(phoneNumber = "11987654321")), parse("ligar para 11 98765-4321"))
        assertEquals(ParseResult.InvalidParameter("make_call", "contact_name", InvalidReason.MISSING), parse("faz uma ligação"))
    }

    @Test
    fun `whatsapp com contato, sem contato e abrir app`() {
        assertEquals(action(DeviceAction.OpenWhatsAppChat(contactName = "maria")), parse("manda mensagem pra Maria no WhatsApp"))
        assertEquals(action(DeviceAction.OpenWhatsAppChat(contactName = "joao")), parse("abre o whatsapp do joão"))
        assertEquals(action(DeviceAction.OpenWhatsAppChat(contactName = "ana")), parse("fala com a Ana no zap"))
        assertEquals(
            ParseResult.InvalidParameter("open_whatsapp_chat", "contact_name", InvalidReason.MISSING),
            parse("manda uma mensagem no whatsapp"),
        )
        assertEquals(action(DeviceAction.OpenApp("whatsapp")), parse("abre o WhatsApp"))
    }

    @Test
    fun lanterna() {
        assertEquals(action(DeviceAction.SetFlashlight(true)), parse("Liga a lanterna"))
        assertEquals(action(DeviceAction.SetFlashlight(false)), parse("desliga a lanterna"))
        assertEquals(action(DeviceAction.SetFlashlight(true)), parse("acende o flash"))
        assertEquals(ParseResult.InvalidParameter("set_flashlight", "on", InvalidReason.MISSING), parse("lanterna"))
    }

    @Test
    fun `consultas de bateria, rede e data e hora`() {
        assertEquals(action(DeviceAction.GetBatteryStatus), parse("quanto tem de bateria?"))
        assertEquals(action(DeviceAction.GetNetworkStatus), parse("Estou conectado?"))
        assertEquals(action(DeviceAction.GetNetworkStatus), parse("tem internet?"))
        assertEquals(action(DeviceAction.GetCurrentDateTime), parse("Que horas são?"))
        assertEquals(action(DeviceAction.GetCurrentDateTime), parse("que dia é hoje"))
    }

    @Test
    fun `wifi, bluetooth e configuracoes`() {
        assertEquals(action(DeviceAction.OpenWifiPanel), parse("abre o Wi-Fi"))
        assertEquals(action(DeviceAction.OpenWifiPanel), parse("liga o wifi"))
        assertEquals(action(DeviceAction.OpenBluetoothSettings), parse("ativa o bluetooth"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.GENERAL)), parse("abre as configurações"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.DISPLAY)), parse("abre os ajustes de brilho"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.SOUND)), parse("abre as configurações de som"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY)), parse("abre as configurações de bateria"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.STORAGE)), parse("configurações de armazenamento"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.APPS)), parse("abrir configurações de aplicativos"))
        assertEquals(action(DeviceAction.OpenSystemSettings(SettingsScreen.LOCATION)), parse("mostra as configurações de localização"))
    }

    @Test
    fun `abrir app`() {
        assertEquals(action(DeviceAction.OpenApp("spotify")), parse("Abre o Spotify"))
        assertEquals(action(DeviceAction.OpenApp("amazon")), parse("abre amazon"))
        assertEquals(action(DeviceAction.OpenApp("banco do brasil")), parse("Kasko, abre o app do Banco do Brasil pra mim"))
        assertEquals(action(DeviceAction.OpenApp("youtube")), parse("você pode abrir o YouTube?"))
        assertEquals(ParseResult.InvalidParameter("open_app", "app_name", InvalidReason.MISSING), parse("abre o aplicativo"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "   ", "me conta uma piada", "qual a capital da França?", "como eu abro uma conta no banco?",
            "daqui a pouco eu volto", "estou com fome", "o que você acha de futebol?", "1 hora e 15",
            "eu gosto de configurar coisas", "que dia lindo",
        ],
    )
    fun `texto livre nao tem intencao`(text: String) {
        assertEquals(ParseResult.NoIntent, parse(text))
    }
}
