package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.logic.PtBrTimeParser.Result
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class PtBrTimeParserTest {

    @ParameterizedTest(name = "\"{0}\" -> {1}:{2}")
    @CsvSource(
        delimiter = '|',
        value = [
            "me acorda às 7 e meia | 7 | 30",
            "às 18h30 | 18 | 30",
            "ÀS 18H30 | 18 | 30",
            "alarme para 06:45 | 6 | 45",
            "alarme às 6h | 6 | 0",
            "alarme às 7 horas | 7 | 0",
            "alarme às 9 e quinze | 9 | 15",
            "alarme ao meio-dia | 12 | 0",
            "alarme ao meio dia e meia | 12 | 30",
            "alarme à meia-noite | 0 | 0",
            "alarme às sete e meia | 7 | 30",
            "alarme às vinte e três e cinquenta e nove | 23 | 59",
            "alarme às dez da noite | 22 | 0",
            "alarme às 3 da tarde | 15 | 0",
            "alarme às 6 da manhã | 6 | 0",
            "alarme às 12 da noite | 0 | 0",
            "alarme às 0:00 | 0 | 0",
            "alarme para as 23:59 | 23 | 59",
        ],
    )
    fun `reconhece horarios`(text: String, hour: Int, minute: Int) {
        assertEquals(Result.Value(ClockTime(hour, minute)), PtBrTimeParser.parseTime(text))
    }

    @ParameterizedTest
    @CsvSource("às 25h", "alarme às 24:00", "alarme às 7:60", "alarme às 13 e 75")
    fun `horario fora do intervalo e OUT_OF_RANGE`(text: String) {
        assertEquals(Result.Invalid(InvalidReason.OUT_OF_RANGE), PtBrTimeParser.parseTime(text))
    }

    @Test
    fun `texto sem horario retorna None`() {
        assertEquals(Result.None, PtBrTimeParser.parseTime("cria um alarme"))
    }

    @ParameterizedTest(name = "\"{0}\" -> {1} s")
    @CsvSource(
        delimiter = '|',
        value = [
            "daqui a 10 minutos | 600",
            "timer de 1 hora e 15 | 4500",
            "timer de uma hora e meia | 5400",
            "daqui a meia hora | 1800",
            "timer de 30 segundos | 30",
            "timer de 2 horas | 7200",
            "timer de 2 minutos e 30 segundos | 150",
            "timer de 1 hora 30 minutos | 5400",
            "daqui a quarenta e cinco minutos | 2700",
            "timer de 24 horas | 86400",
            "timer de 1 segundo | 1",
        ],
    )
    fun `reconhece duracoes`(text: String, seconds: Int) {
        assertEquals(Result.Value(seconds), PtBrTimeParser.parseDuration(text))
    }

    @ParameterizedTest
    @CsvSource("timer de 25 horas", "timer de 0 segundos", "daqui a 24 horas e 1 segundo", "timer de 999999999 horas")
    fun `duracao fora do intervalo e OUT_OF_RANGE`(text: String) {
        assertEquals(Result.Invalid(InvalidReason.OUT_OF_RANGE), PtBrTimeParser.parseDuration(text))
    }

    @Test
    fun `texto sem duracao retorna None`() {
        assertEquals(Result.None, PtBrTimeParser.parseDuration("daqui a pouco"))
    }
}
