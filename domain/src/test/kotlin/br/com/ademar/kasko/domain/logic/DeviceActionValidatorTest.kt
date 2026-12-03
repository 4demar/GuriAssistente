package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.SettingsScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DeviceActionValidatorTest {

    private fun invalid(param: String) = ValidationResult.Invalid(param, FailureReason.INVALID_PARAMETER)
    private fun missing(param: String) = ValidationResult.Invalid(param, FailureReason.MISSING_PARAMETER)

    @Test
    fun `alarme aceita limites de hora e minuto`() {
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetAlarm(0, 0)))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetAlarm(23, 59)))
    }

    @Test
    fun `alarme rejeita hora e minuto fora dos limites`() {
        assertEquals(invalid("hour"), DeviceActionValidator.validate(DeviceAction.SetAlarm(24, 0)))
        assertEquals(invalid("hour"), DeviceActionValidator.validate(DeviceAction.SetAlarm(-1, 0)))
        assertEquals(invalid("minute"), DeviceActionValidator.validate(DeviceAction.SetAlarm(7, 60)))
        assertEquals(invalid("minute"), DeviceActionValidator.validate(DeviceAction.SetAlarm(7, -1)))
    }

    @Test
    fun `timer aceita 1 a 86400 segundos e rejeita fora disso`() {
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetTimer(1)))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetTimer(86_400)))
        assertEquals(invalid("duration_seconds"), DeviceActionValidator.validate(DeviceAction.SetTimer(0)))
        assertEquals(invalid("duration_seconds"), DeviceActionValidator.validate(DeviceAction.SetTimer(86_401)))
    }

    @Test
    fun `rotulo aceita ate 100 caracteres`() {
        val ok = "a".repeat(100)
        val tooLong = "a".repeat(101)
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetAlarm(7, 30, ok)))
        assertEquals(invalid("label"), DeviceActionValidator.validate(DeviceAction.SetAlarm(7, 30, tooLong)))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetTimer(60, ok)))
        assertEquals(invalid("label"), DeviceActionValidator.validate(DeviceAction.SetTimer(60, tooLong)))
    }

    @Test
    fun `ligacao e whatsapp exigem contato ou numero`() {
        assertEquals(missing("contact_name"), DeviceActionValidator.validate(DeviceAction.MakeCall()))
        assertEquals(missing("contact_name"), DeviceActionValidator.validate(DeviceAction.MakeCall(" ", "")))
        assertEquals(missing("contact_name"), DeviceActionValidator.validate(DeviceAction.OpenWhatsAppChat()))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.MakeCall("Maria")))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.MakeCall(phoneNumber = "11999998888")))
        assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.OpenWhatsAppChat("João")))
    }

    @Test
    fun `abrir app exige nome e acoes sem parametros sao validas`() {
        assertEquals(missing("app_name"), DeviceActionValidator.validate(DeviceAction.OpenApp("  ")))
        listOf(
            DeviceAction.OpenApp("Spotify"),
            DeviceAction.GetBatteryStatus,
            DeviceAction.GetNetworkStatus,
            DeviceAction.GetCurrentDateTime,
            DeviceAction.SetFlashlight(true),
            DeviceAction.OpenWifiPanel,
            DeviceAction.OpenBluetoothSettings,
            DeviceAction.OpenSystemSettings(SettingsScreen.SOUND),
        ).forEach { assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(it), it.toString()) }
    }
}
