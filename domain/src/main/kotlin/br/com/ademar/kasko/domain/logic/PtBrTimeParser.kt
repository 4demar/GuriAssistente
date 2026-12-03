package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.core.text.TextNormalizer

/** Horário de relógio em 24 horas (00:00 a 23:59). */
data class ClockTime(val hour: Int, val minute: Int)

/**
 * Extrai horários e durações de texto em pt-BR (Requisitos 9.2, 9.5 e 9.8).
 *
 * O texto é normalizado com [TextNormalizer] e os números por extenso de zero a
 * cinquenta e nove são convertidos em dígitos antes da busca. Todas as `Regex` são
 * compiladas uma única vez (9.7).
 */
object PtBrTimeParser {

    /** Resultado da extração de um valor do texto. */
    sealed interface Result<out T> {
        data class Value<T>(val value: T) : Result<T>

        /** Expressão reconhecida, mas com valor inválido (fora de 00:00–23:59 ou de 1–86.400 s). */
        data class Invalid(val reason: InvalidReason) : Result<Nothing>

        /** Nenhuma expressão reconhecida; quem chama decide se isso é `MISSING`. */
        data object None : Result<Nothing>
    }

    const val MIN_DURATION_SECONDS = 1
    const val MAX_DURATION_SECONDS = 86_400

    private const val UNIT_WORDS =
        "um|uma|dois|duas|tres|quatro|cinco|seis|sete|oito|nove"

    private val NUMBER_WORDS: Map<String, Int> = mapOf(
        "zero" to 0, "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3,
        "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9,
        "dez" to 10, "onze" to 11, "doze" to 12, "treze" to 13, "quatorze" to 14,
        "catorze" to 14, "quinze" to 15, "dezesseis" to 16, "dezasseis" to 16,
        "dezessete" to 17, "dezassete" to 17, "dezoito" to 18, "dezenove" to 19,
        "dezanove" to 19, "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50,
    )

    private val COMPOUND_TENS = Regex("\\b(vinte|trinta|quarenta|cinquenta) e ($UNIT_WORDS)\\b")
    private val SINGLE_NUMBER = Regex("\\b(" + NUMBER_WORDS.keys.joinToString("|") + ")\\b")
    private val MIDDAY = Regex("\\bmeio[- ]dia\\b")
    private val MIDNIGHT = Regex("\\bmeia[- ]noite\\b")

    // Horários, em ordem de prioridade.
    private val TIME_COLON = Regex("\\b(\\d{1,3}):(\\d{1,2})\\b")
    private val TIME_AND = Regex("\\b(\\d{1,3})(?: ?h(?:oras?)?)? e (meia|\\d{1,3})(?: minutos?)?\\b")
    private val TIME_H_MIN = Regex("\\b(\\d{1,3}) ?h ?(\\d{1,2})\\b")
    private val TIME_H = Regex("\\b(\\d{1,3}) ?h(?:oras?)?\\b")
    private val TIME_AT = Regex("\\b(?:as|para) (\\d{1,3})\\b")
    private val PERIOD = Regex("\\bd[ae] (manha|tarde|noite|madrugada)\\b")

    // Durações.
    private const val UNIT = "horas?|h|minutos?|min|segundos?|seg|s"
    private val DURATION = Regex(
        "\\b(\\d{1,9}) ?($UNIT)\\b(?: e (meia|\\d{1,9})(?: ($UNIT)\\b)?| (\\d{1,9}) ?($UNIT)\\b)?",
    )
    private val HALF_HOUR = Regex("\\bmeia hora\\b")

    /** Primeiro horário encontrado em [text], em 24 horas. */
    fun parseTime(text: String): Result<ClockTime> {
        val prepared = MIDNIGHT.replace(MIDDAY.replace(prepare(text), "12h"), "0h")

        val (hourRaw, minuteRaw) = TIME_COLON.find(prepared)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: TIME_AND.find(prepared)?.let {
                it.groupValues[1] to (if (it.groupValues[2] == "meia") "30" else it.groupValues[2])
            }
            ?: TIME_H_MIN.find(prepared)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: TIME_H.find(prepared)?.let { it.groupValues[1] to "0" }
            ?: TIME_AT.find(prepared)?.let { it.groupValues[1] to "0" }
            ?: return Result.None

        var hour = hourRaw.toInt()
        val minute = minuteRaw.toInt()
        val period = PERIOD.find(prepared)?.groupValues?.get(1)
        if (period == "tarde" || period == "noite") {
            if (hour in 1..11) hour += 12 else if (hour == 12 && period == "noite") hour = 0
        } else if (period == "madrugada" && hour == 12) {
            hour = 0
        }
        if (hour !in 0..23 || minute !in 0..59) return Result.Invalid(InvalidReason.OUT_OF_RANGE)
        return Result.Value(ClockTime(hour, minute))
    }

    /** Primeira duração encontrada em [text], em segundos (1 a 86.400). */
    fun parseDuration(text: String): Result<Int> {
        val prepared = prepare(text)
        val seconds: Long = DURATION.find(prepared)?.let { m ->
            val g = m.groupValues
            val firstUnit = unitSeconds(g[2])
            var total = g[1].toLong() * firstUnit
            when {
                g[3] == "meia" -> total += firstUnit / 2
                g[3].isNotEmpty() -> total += g[3].toLong() *
                    (if (g[4].isNotEmpty()) unitSeconds(g[4]) else nextLowerUnit(firstUnit))
                g[5].isNotEmpty() -> total += g[5].toLong() * unitSeconds(g[6])
            }
            total
        } ?: if (HALF_HOUR.containsMatchIn(prepared)) 1_800L else return Result.None

        if (seconds !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) {
            return Result.Invalid(InvalidReason.OUT_OF_RANGE)
        }
        return Result.Value(seconds.toInt())
    }

    /** Normaliza o texto e converte números por extenso (0 a 59) em dígitos. */
    internal fun prepare(text: String): String {
        val normalized = TextNormalizer.normalize(text)
        val compounds = COMPOUND_TENS.replace(normalized) {
            (NUMBER_WORDS.getValue(it.groupValues[1]) + NUMBER_WORDS.getValue(it.groupValues[2])).toString()
        }
        return SINGLE_NUMBER.replace(compounds) { NUMBER_WORDS.getValue(it.value).toString() }
    }

    private fun unitSeconds(unit: String): Long = when {
        unit.startsWith("h") -> 3_600L
        unit.startsWith("m") -> 60L
        else -> 1L
    }

    private fun nextLowerUnit(unitSeconds: Long): Long = if (unitSeconds == 3_600L) 60L else 1L
}
