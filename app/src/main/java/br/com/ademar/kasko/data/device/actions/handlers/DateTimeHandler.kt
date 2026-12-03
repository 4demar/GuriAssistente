package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.repository.Clock
import java.time.DayOfWeek
import java.time.LocalDateTime
import javax.inject.Inject

/** 8.21: data e hora atuais no fuso do dispositivo ([Clock.zone]), com dia da semana em pt-BR. */
class DateTimeHandler @Inject constructor(
    private val clock: Clock,
) : DeviceActionHandler<DeviceAction.GetCurrentDateTime> {

    override suspend fun handle(action: DeviceAction.GetCurrentDateTime): DeviceActionResult {
        val data = DateTimeMapper.map(clock.localDateTime())
        return ResultDescriptions.successResult(ResultDescriptions.dateTime(data), data)
    }
}

object DateTimeMapper {
    fun map(dateTime: LocalDateTime): ActionData.DateTime = ActionData.DateTime(
        day = dateTime.dayOfMonth,
        month = dateTime.monthValue,
        year = dateTime.year,
        dayOfWeek = weekdayPtBr(dateTime.dayOfWeek),
        hour = dateTime.hour,
        minute = dateTime.minute,
    )

    /** Tabela fixa: não depende dos dados de locale do aparelho. */
    fun weekdayPtBr(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "segunda-feira"
        DayOfWeek.TUESDAY -> "terça-feira"
        DayOfWeek.WEDNESDAY -> "quarta-feira"
        DayOfWeek.THURSDAY -> "quinta-feira"
        DayOfWeek.FRIDAY -> "sexta-feira"
        DayOfWeek.SATURDAY -> "sábado"
        DayOfWeek.SUNDAY -> "domingo"
    }
}
