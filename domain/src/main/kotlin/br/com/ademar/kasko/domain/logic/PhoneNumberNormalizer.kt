package br.com.ademar.kasko.domain.logic

/**
 * Normaliza números de telefone para o formato aceito por `https://wa.me/<número>` (Requisito 8.11):
 * apenas dígitos, sem "+", com o código do país incluído.
 *
 * Regras:
 * - Separadores de formatação (espaço, parênteses, hífen, ponto, barra) são ignorados.
 * - `+` no início ou o prefixo internacional `00` indicam que o número já traz o código do país.
 * - A notação `0xx<DDD>` (tronco + marcador de operadora) é aceita e descartada.
 * - Um `0` inicial é o prefixo de tronco nacional e é removido; em seguida o código da região é acrescentado.
 *   Para o Brasil (55), o código de operadora de 2 dígitos que segue o tronco (ex.: `0 15 11 ...`) também é removido.
 * - Sem prefixo, o código da região é acrescentado, exceto quando o número já começa com ele e tem
 *   o tamanho de um número internacional (Brasil: 12–13 dígitos começando com 55).
 * - O resultado tem de 8 a 15 dígitos (limite E.164) e não começa com 0; caso contrário retorna `null`.
 */
object PhoneNumberNormalizer {

    const val MIN_DIGITS = 8
    const val MAX_DIGITS = 15

    private const val BRAZIL = "55"
    private val SEPARATORS = setOf(' ', '\u00A0', '(', ')', '-', '.', '/', '\t')
    private val CARRIER_PLACEHOLDER = Regex("^0[xX]{2}")

    /**
     * @param raw número como armazenado no contato ou falado (ex.: "(11) 98765-4321", "+55 11 98765 4321").
     * @param regionCountryCode código de país da região do dispositivo (ex.: "55" ou "+55").
     * @return número só com dígitos e código de país, ou `null` se a entrada for inválida.
     */
    fun toWhatsAppNumber(raw: String, regionCountryCode: String): String? {
        val region = regionCountryCode.trim().removePrefix("+")
        if (region.length !in 1..3 || !region.all { it.isAsciiDigit() } || region[0] == '0') return null

        val text = raw.trim()
        if (text.isEmpty()) return null
        val hasPlus = text[0] == '+'
        var body = (if (hasPlus) text.substring(1) else text).filterNot { it in SEPARATORS }
        // Notação "0xx<DDD>": tronco + marcador de operadora; ambos são descartados.
        val carrierPlaceholder = !hasPlus && CARRIER_PLACEHOLDER.containsMatchIn(body)
        if (carrierPlaceholder) body = body.substring(3)
        val digits = body
        if (digits.isEmpty() || !digits.all { it.isAsciiDigit() }) return null

        val result = when {
            carrierPlaceholder -> region + digits
            hasPlus -> digits
            digits.startsWith("00") -> digits.substring(2)
            digits.startsWith("0") -> region + stripCarrierCode(digits.substring(1), region)
            alreadyHasCountryCode(digits, region) -> digits
            else -> region + digits
        }
        return result.takeIf { it.length in MIN_DIGITS..MAX_DIGITS && it[0] != '0' }
    }

    /** Brasil: após o tronco, DDD + número tem 10–11 dígitos; 12–13 indicam operadora (2 dígitos) à frente. */
    private fun stripCarrierCode(national: String, region: String): String =
        if (region == BRAZIL && national.length in 12..13) national.substring(2) else national

    private fun alreadyHasCountryCode(digits: String, region: String): Boolean {
        if (!digits.startsWith(region)) return false
        return if (region == BRAZIL) {
            // 10–11 dígitos é DDD + número (o DDD 55 existe); 12–13 é 55 + DDD + número.
            digits.length in 12..13
        } else {
            digits.length >= region.length + 9
        }
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
}
