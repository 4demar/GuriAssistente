package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.repository.ConfirmationOutcome

/** O que fazer depois da confirmação da ligação. */
enum class CallDecision {
    /** `ACTION_CALL` (8.8). */
    PLACE_CALL,

    /** `ACTION_DIAL` com o número preenchido, sem ligar, e aviso de falta de permissão (8.9, 14.7). */
    OPEN_DIALER,

    /** Recusa ou 10 s sem resposta: nada é aberto (16.12). */
    CANCEL,
}

/** Regras puras do `CallHandler`. */
object CallPlan {

    const val MIN_DIGITS = 3
    const val MAX_DIGITS = 20

    private val ALLOWED = Regex("""^\+?[0-9*#\s().\-/]+$""")
    private val FORMATTING = Regex("""[\s().\-/]""")

    /**
     * Tabela de decisão: só CONFIRMED segue; com `CALL_PHONE` liga, sem ela abre o discador.
     * A confirmação vem antes em todos os casos (desenho: resolve → ConfirmationGateway → CALL/DIAL).
     */
    fun decide(outcome: ConfirmationOutcome, callPermissionGranted: Boolean): CallDecision = when (outcome) {
        ConfirmationOutcome.CONFIRMED -> if (callPermissionGranted) CallDecision.PLACE_CALL else CallDecision.OPEN_DIALER
        ConfirmationOutcome.DECLINED, ConfirmationOutcome.TIMEOUT -> CallDecision.CANCEL
    }

    /**
     * Número discável para `tel:`: aceita `+` inicial, dígitos, `*`, `#` e separadores de
     * formatação (removidos). Exige de [MIN_DIGITS] a [MAX_DIGITS] dígitos (números curtos de
     * serviço como 190 são válidos). Qualquer outro caractere → null (INVALID_NUMBER).
     */
    fun dialableNumber(raw: String): String? {
        val text = raw.trim()
        if (!ALLOWED.matches(text)) return null
        val cleaned = text.replace(FORMATTING, "")
        val digits = cleaned.count { it in '0'..'9' }
        return cleaned.takeIf { digits in MIN_DIGITS..MAX_DIGITS }
    }
}
