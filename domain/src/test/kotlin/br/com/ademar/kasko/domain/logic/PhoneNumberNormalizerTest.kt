package br.com.ademar.kasko.domain.logic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class PhoneNumberNormalizerTest {

    @ParameterizedTest(name = "\"{0}\" (região {1}) -> {2}")
    @CsvSource(
        delimiter = '|',
        value = [
            // Sem código de país: acrescenta o da região
            "(11) 98765-4321 | 55 | 5511987654321",
            "11 3456-7890 | 55 | 551134567890",
            "55 99123-4567 | 55 | 5555991234567", // DDD 55 (RS), sem código de país
            // Já com código de país
            "+55 (11) 98765-4321 | 55 | 5511987654321",
            "+1 212-555-1234 | 55 | 12125551234",
            "0055 11 98765 4321 | 55 | 5511987654321",
            "00 351 912 345 678 | 55 | 351912345678",
            "5511987654321 | 55 | 5511987654321",
            "55 55 99123-4567 | 55 | 5555991234567",
            // Prefixo de tronco e de operadora (Brasil)
            "011 98765-4321 | 55 | 5511987654321",
            "0 15 11 98765-4321 | 55 | 5511987654321",
            "(0xx21) 3456-7890 | 55 | 552134567890",
            "021 21 3456-7890 | 55 | 552134567890",
            // Código da região com '+' e outras regiões
            "(11) 98765-4321 | +55 | 5511987654321",
            "020 7946 0958 | 44 | 442079460958",
            "212.555.1234 | 1 | 12125551234",
            "1 212 555 1234 | 1 | 12125551234",
        ],
    )
    fun `normaliza para formato internacional so com digitos`(raw: String, region: String, expected: String?) {
        assertEquals(expected, PhoneNumberNormalizer.toWhatsAppNumber(raw, region))
    }

    @ParameterizedTest(name = "\"{0}\" -> null")
    @ValueSource(
        strings = [
            "",
            "   ",
            "+",
            "abc",
            "11 9876x4321",
            "+55 +11 98765",
            "123",
            "+1234567", // 7 dígitos
            "+1234567890123456", // 16 dígitos
            "+0 11 98765 4321", // código de país não pode começar com 0
            "000 11 98765 4321",
        ],
    )
    fun `entradas invalidas retornam null`(raw: String) {
        assertNull(PhoneNumberNormalizer.toWhatsAppNumber(raw, "55"))
    }

    @ParameterizedTest(name = "região \"{0}\" -> null")
    @ValueSource(strings = ["", "+", "abc", "0", "055", "1234"])
    fun `codigo de regiao invalido retorna null`(region: String) {
        assertNull(PhoneNumberNormalizer.toWhatsAppNumber("(11) 98765-4321", region))
    }

    @ParameterizedTest(name = "resultado de \"{0}\" tem 8 a 15 dígitos")
    @ValueSource(strings = ["+12345678", "+123456789012345"])
    fun `limites de tamanho sao inclusivos`(raw: String) {
        val result = PhoneNumberNormalizer.toWhatsAppNumber(raw, "55")
        assertEquals(raw.removePrefix("+"), result)
    }
}
