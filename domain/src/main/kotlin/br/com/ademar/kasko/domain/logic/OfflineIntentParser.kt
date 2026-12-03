package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.DeviceAction
import java.time.LocalDateTime

/** Reconhece Device_Actions em texto pt-BR sem rede (Requisito 9). */
interface OfflineIntentParser {
    fun parse(text: String, now: LocalDateTime): ParseResult
}

sealed interface ParseResult {
    data class Action(val action: DeviceAction) : ParseResult

    /** Intenção reconhecida com parâmetro ausente ou fora do intervalo. `actionName` é o `toolName`. */
    data class InvalidParameter(
        val actionName: String,
        val parameter: String,
        val reason: InvalidReason,
    ) : ParseResult

    data object NoIntent : ParseResult
}

enum class InvalidReason { MISSING, OUT_OF_RANGE }
