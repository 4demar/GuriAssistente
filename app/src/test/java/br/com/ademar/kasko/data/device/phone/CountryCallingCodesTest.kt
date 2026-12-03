package br.com.ademar.kasko.data.device.phone

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CountryCallingCodesTest {

    @Test
    fun `ISO conhecido sem diferenciar maiusculas`() {
        assertEquals("55", CountryCallingCodes.forIso("br"))
        assertEquals("351", CountryCallingCodes.forIso(" PT "))
        assertEquals("1", CountryCallingCodes.forIso("us"))
        assertNull(CountryCallingCodes.forIso(""))
        assertNull(CountryCallingCodes.forIso(null))
        assertNull(CountryCallingCodes.forIso("ZZ"))
    }

    @Test
    fun `usa o primeiro candidato conhecido e cai no padrao 55`() {
        assertEquals("54", CountryCallingCodes.resolve(listOf("", "ar", "br")))
        assertEquals("351", CountryCallingCodes.resolve(listOf(null, "xx", "PT")))
        assertEquals(CountryCallingCodes.DEFAULT, CountryCallingCodes.resolve(listOf(null, "", "zz")))
        assertEquals("55", CountryCallingCodes.DEFAULT)
    }

    @Test
    fun `link do WhatsApp e ordem dos pacotes`() {
        assertEquals("https://wa.me/5511987654321", WhatsAppLink.url("5511987654321"))
        assertEquals("com.whatsapp", WhatsAppLink.firstInstalled { true })
        assertEquals("com.whatsapp.w4b", WhatsAppLink.firstInstalled { it == "com.whatsapp.w4b" })
        assertNull(WhatsAppLink.firstInstalled { false })
    }
}
