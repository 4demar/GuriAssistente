package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.core.log.LogSink
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.data.device.contacts.ContactPhone
import br.com.ademar.kasko.data.device.contacts.ContactResolver
import br.com.ademar.kasko.data.device.contacts.ContactSource
import br.com.ademar.kasko.data.device.phone.PhoneIntents
import br.com.ademar.kasko.data.device.phone.RegionCallingCodeProvider
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import br.com.ademar.kasko.domain.testing.FakeConfirmationGateway
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakePhoneIntents(
    var callWorks: Boolean = true,
    var dialerWorks: Boolean = true,
    var whatsAppPackage: String? = "com.whatsapp",
) : PhoneIntents {
    val events = mutableListOf<String>()
    override fun startCall(number: String) = callWorks.also { events += "CALL $number" }
    override fun openDialer(number: String) = dialerWorks.also { events += "DIAL $number" }
    override fun installedWhatsAppPackage() = whatsAppPackage
    override fun openWhatsApp(packageName: String, url: String) = true.also { events += "WA $packageName $url" }
}

private class Env {
    val granted = mutableSetOf("android.permission.READ_CONTACTS", "android.permission.CALL_PHONE")
    var contactQueries = 0
    var phones = listOf(ContactPhone("João", "(11) 98765-4321"), ContactPhone("Ana A", "111"), ContactPhone("Ana B", "222"))
    val permissions = PermissionChecker { it in granted }
    val resolver = ContactResolver(
        permissions,
        ContactSource { contactQueries++; phones },
        SafeLogger(isDebugBuild = false, sink = LogSink { _, _, _, _ -> }),
    )
    val phone = FakePhoneIntents()
    val gateway = FakeConfirmationGateway(autoOutcome = ConfirmationOutcome.CONFIRMED)
    val call = CallHandler(resolver, gateway, permissions, phone)
    val whatsApp = WhatsAppHandler(resolver, phone, RegionCallingCodeProvider { "55" })
}

class CallPlanTest {

    @Test
    fun `tabela de decisao da ligacao`() {
        assertEquals(CallDecision.PLACE_CALL, CallPlan.decide(ConfirmationOutcome.CONFIRMED, true))
        assertEquals(CallDecision.OPEN_DIALER, CallPlan.decide(ConfirmationOutcome.CONFIRMED, false))
        listOf(true, false).forEach { granted ->
            assertEquals(CallDecision.CANCEL, CallPlan.decide(ConfirmationOutcome.DECLINED, granted))
            assertEquals(CallDecision.CANCEL, CallPlan.decide(ConfirmationOutcome.TIMEOUT, granted))
        }
    }

    @Test
    fun `numero discavel remove formatacao e rejeita texto`() {
        assertEquals("11987654321", CallPlan.dialableNumber(" (11) 98765-4321 "))
        assertEquals("+5511987654321", CallPlan.dialableNumber("+55 11 98765.4321"))
        assertEquals("190", CallPlan.dialableNumber("190"))
        assertEquals("*144#", CallPlan.dialableNumber("*144#"))
        assertNull(CallPlan.dialableNumber("12"))
        assertNull(CallPlan.dialableNumber("liga 1234"))
        assertNull(CallPlan.dialableNumber("11+9999"))
        assertNull(CallPlan.dialableNumber(""))
    }
}

class CallHandlerTest {

    @Test
    fun `confirmada com CALL_PHONE liga com ACTION_CALL`() = runTest {
        val env = Env()
        val result = env.call.handle(DeviceAction.MakeCall(contactName = "joão"))
        assertTrue(result is DeviceActionResult.Success, "$result")
        assertEquals(listOf(CallTarget("João", "11987654321")), env.gateway.requests.map { it.target })
        assertEquals(10_000L, env.gateway.requests.single().timeoutMillis)
        assertEquals(listOf("CALL 11987654321"), env.phone.events)
    }

    @Test
    fun `confirmada sem CALL_PHONE abre o discador e avisa`() = runTest {
        val env = Env().apply { granted -= "android.permission.CALL_PHONE" }
        val result = env.call.handle(DeviceAction.MakeCall(phoneNumber = "11 5555-0000"))
        assertTrue(result is DeviceActionResult.Success)
        assertTrue(result.description.endsWith(CallHandler.MISSING_CALL_PERMISSION), result.description)
        assertEquals(listOf("DIAL 1155550000"), env.phone.events)
    }

    @Test
    fun `ACTION_CALL que nao inicia cai no discador`() = runTest {
        val env = Env().apply { phone.callWorks = false }
        val result = env.call.handle(DeviceAction.MakeCall(phoneNumber = "1155550000"))
        assertTrue(result is DeviceActionResult.Success)
        assertEquals(listOf("CALL 1155550000", "DIAL 1155550000"), env.phone.events)
    }

    @Test
    fun `recusa e timeout cancelam sem abrir nada`() = runTest {
        listOf(ConfirmationOutcome.DECLINED, ConfirmationOutcome.TIMEOUT).forEach { outcome ->
            val env = Env().apply { gateway.autoOutcome = outcome }
            val result = env.call.handle(DeviceAction.MakeCall(phoneNumber = "1155550000"))
            assertEquals(FailureReason.CALL_CANCELLED, (result as DeviceActionResult.Failure).reason)
            assertTrue(env.phone.events.isEmpty())
        }
    }

    @Test
    fun `sem resposta em 10 s cancela`() = runTest {
        val env = Env().apply { gateway.autoOutcome = null }
        val result = env.call.handle(DeviceAction.MakeCall(phoneNumber = "1155550000"))
        assertEquals(FailureReason.CALL_CANCELLED, (result as DeviceActionResult.Failure).reason)
        assertTrue(env.phone.events.isEmpty())
    }

    @Test
    fun `contato ambiguo, ausente, sem permissao ou numero invalido nao pedem confirmacao`() = runTest {
        val cases = listOf(
            DeviceAction.MakeCall(contactName = "ana") to null,
            DeviceAction.MakeCall(contactName = "Zé") to FailureReason.CONTACT_NOT_FOUND,
            DeviceAction.MakeCall(phoneNumber = "abc") to FailureReason.INVALID_NUMBER,
        )
        cases.forEach { (action, reason) ->
            val env = Env()
            val result = env.call.handle(action)
            if (reason == null) {
                assertEquals(2, (result as DeviceActionResult.Candidates).options.size)
            } else {
                assertEquals(reason, (result as DeviceActionResult.Failure).reason)
            }
            assertTrue(env.gateway.requests.isEmpty() && env.phone.events.isEmpty())
        }
        val env = Env().apply { granted -= "android.permission.READ_CONTACTS" }
        val result = env.call.handle(DeviceAction.MakeCall(contactName = "João"))
        assertEquals(FailureReason.CONTACTS_PERMISSION_DENIED, (result as DeviceActionResult.Failure).reason)
        assertTrue(env.gateway.requests.isEmpty() && env.phone.events.isEmpty())
    }
}

class WhatsAppHandlerTest {

    @Test
    fun `abre wa me com codigo da regiao e setPackage`() = runTest {
        val env = Env()
        val result = env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(contactName = "JOAO"))
        assertTrue(result is DeviceActionResult.Success, "$result")
        assertEquals(listOf("WA com.whatsapp https://wa.me/5511987654321"), env.phone.events)
    }

    @Test
    fun `numero internacional mantem o codigo e usa o Business se for o unico`() = runTest {
        val env = Env().apply { phone.whatsAppPackage = "com.whatsapp.w4b" }
        env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(phoneNumber = "+351 912 345 678"))
        assertEquals(listOf("WA com.whatsapp.w4b https://wa.me/351912345678"), env.phone.events)
    }

    @Test
    fun `nao instalado falha sem ler contatos nem abrir nada`() = runTest {
        val env = Env().apply { phone.whatsAppPackage = null }
        val result = env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(contactName = "João"))
        assertEquals(FailureReason.WHATSAPP_NOT_INSTALLED, (result as DeviceActionResult.Failure).reason)
        assertEquals(0, env.contactQueries)
        assertTrue(env.phone.events.isEmpty())
    }

    @Test
    fun `numero invalido, contato ausente e candidatos nao abrem o WhatsApp`() = runTest {
        val env = Env()
        val invalid = env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(phoneNumber = "123"))
        assertEquals(FailureReason.INVALID_NUMBER, (invalid as DeviceActionResult.Failure).reason)
        val missing = env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(contactName = "Zé"))
        assertEquals(FailureReason.CONTACT_NOT_FOUND, (missing as DeviceActionResult.Failure).reason)
        assertTrue(env.whatsApp.handle(DeviceAction.OpenWhatsAppChat(contactName = "ana")) is DeviceActionResult.Candidates)
        assertTrue(env.phone.events.isEmpty())
    }
}
