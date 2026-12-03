package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.Candidate
import br.com.ademar.kasko.domain.model.ChargingState
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.model.SettingsScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ResultDescriptionsTest {

    private fun assertValid(text: String) {
        assertTrue(text.isNotBlank(), "descrição vazia")
        assertTrue(text.length <= ResultDescriptions.MAX_LENGTH, "descrição com ${text.length} caracteres")
        assertFalse(Character.isHighSurrogate(text.last()), "termina com metade de par substituto")
    }

    @Test
    fun `sanitize usa fallback para texto vazio`() {
        assertEquals(ResultDescriptions.DEFAULT_TEXT, ResultDescriptions.sanitize("   "))
        assertEquals(ResultDescriptions.DEFAULT_TEXT, ResultDescriptions.sanitize(null))
        assertEquals("ok", ResultDescriptions.sanitize("  ok "))
    }

    @Test
    fun `truncate mantem texto curto e corta texto longo em 500`() {
        val exact = "a".repeat(500)
        assertEquals(exact, ResultDescriptions.truncate(exact))
        val cut = ResultDescriptions.truncate("a".repeat(800))
        assertEquals(500, cut.length)
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun `truncate nao separa par substituto`() {
        // Emoji (2 unidades UTF-16) posicionado sobre o ponto de corte (índices 498–499).
        val text = "a".repeat(498) + "😀" + "b".repeat(10)
        val cut = ResultDescriptions.truncate(text)
        assertValid(cut)
        assertFalse(cut.any { Character.isSurrogate(it) })
        assertEquals("a".repeat(498) + "…", cut)

        val emojis = "😀".repeat(400)
        val cutEmojis = ResultDescriptions.truncate(emojis)
        assertValid(cutEmojis)
        val body = cutEmojis.dropLast(1)
        assertEquals("😀".repeat(body.length / 2), body)
    }

    @Test
    fun `descricoes de sucesso em pt-BR`() {
        assertEquals("A bateria está em 80% e carregando.", ResultDescriptions.battery(ActionData.Battery(80, ChargingState.CHARGING)))
        assertEquals("A bateria está em 100% com carga completa.", ResultDescriptions.battery(ActionData.Battery(100, ChargingState.FULL)))
        assertEquals("Sem conexão de rede no momento.", ResultDescriptions.network(ActionData.Network(NetworkType.NONE, false)))
        assertEquals(
            "Hoje é segunda-feira, 5 de maio de 2025, e são 07:05.",
            ResultDescriptions.dateTime(ActionData.DateTime(5, 5, 2025, "segunda-feira", 7, 5)),
        )
        assertEquals("Alarme criado para as 07:30 com o rótulo \"Academia\".", ResultDescriptions.alarmSet(7, 30, "Academia"))
        assertEquals("Timer de 1 hora e 15 minutos iniciado.", ResultDescriptions.timerSet(4_500))
        assertEquals("Timer de 10 minutos iniciado.", ResultDescriptions.success(DeviceAction.SetTimer(600)))
        assertEquals("Lanterna ligada.", ResultDescriptions.success(DeviceAction.SetFlashlight(true)))
    }

    @Test
    fun `toda acao e todo motivo de falha geram descricao valida`() {
        val actions = listOf(
            DeviceAction.OpenApp("x".repeat(1_000)),
            DeviceAction.GetBatteryStatus,
            DeviceAction.GetNetworkStatus,
            DeviceAction.GetCurrentDateTime,
            DeviceAction.SetAlarm(23, 59, "r"),
            DeviceAction.SetTimer(86_400),
            DeviceAction.MakeCall(),
            DeviceAction.OpenWhatsAppChat(phoneNumber = "5511999998888"),
            DeviceAction.SetFlashlight(false),
            DeviceAction.OpenWifiPanel,
            DeviceAction.OpenBluetoothSettings,
        ) + SettingsScreen.entries.map { DeviceAction.OpenSystemSettings(it) }
        actions.forEach { assertValid(ResultDescriptions.success(it)) }

        FailureReason.entries.forEach { reason ->
            assertValid(ResultDescriptions.failure(reason))
            assertValid(ResultDescriptions.failure(reason, "😀".repeat(600)))
        }
    }

    @Test
    fun `falhas indicam o nome procurado e o parametro invalido`() {
        assertTrue(ResultDescriptions.failure(FailureReason.CONTACT_NOT_FOUND, "Maria").contains("Maria"))
        assertTrue(ResultDescriptions.failure(FailureReason.APP_NOT_FOUND, "Spotify").contains("Spotify"))
        val invalid = DeviceActionValidator.validate(DeviceAction.SetAlarm(25, 0)) as ValidationResult.Invalid
        val result = ResultDescriptions.invalidResult(invalid)
        assertEquals(FailureReason.INVALID_PARAMETER, result.reason)
        assertTrue(result.description.contains("hora"))
    }

    @Test
    fun `candidatos e fabricas de resultado`() {
        val res = ResultDescriptions.candidatesResult(
            "Maria",
            listOf(Candidate("Maria Silva", "11999990000"), Candidate("Maria Souza")),
        )
        assertFalse(res.success)
        assertTrue(res.description.contains("Maria Silva (11999990000)"))
        assertTrue(res.description.contains("Maria Souza"))
        assertValid(ResultDescriptions.candidates("q", List(200) { "Contato número $it" }))

        assertEquals(ResultDescriptions.DEFAULT_TEXT, ResultDescriptions.successResult("").description)
        assertEquals("Ligando para Ana (11988887777).", ResultDescriptions.callStarted(CallTarget("Ana", "11988887777")))
        assertEquals("Ligando para 190.", ResultDescriptions.callStarted(CallTarget(null, "190")))
    }
}
