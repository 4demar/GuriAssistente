package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import javax.inject.Inject

/**
 * 8.7/8.20: cria o alarme pelo app de relógio. Se nenhuma Activity tratar o Intent
 * (`ActivityNotFoundException`/`SecurityException` no [ActivityLauncher]), devolve NO_CLOCK_APP.
 */
class AlarmHandler @Inject constructor(
    private val launcher: ActivityLauncher,
) : DeviceActionHandler<DeviceAction.SetAlarm> {

    override suspend fun handle(action: DeviceAction.SetAlarm): DeviceActionResult =
        if (launcher.start(ClockIntentPlan.alarm(action).toIntent())) {
            ResultDescriptions.successResult(ResultDescriptions.alarmSet(action.hour, action.minute, action.label))
        } else {
            ResultDescriptions.failureResult(FailureReason.NO_CLOCK_APP)
        }
}

/** 8.7/8.20: inicia o timer pelo app de relógio; sem app de relógio → NO_CLOCK_APP. */
class TimerHandler @Inject constructor(
    private val launcher: ActivityLauncher,
) : DeviceActionHandler<DeviceAction.SetTimer> {

    override suspend fun handle(action: DeviceAction.SetTimer): DeviceActionResult =
        if (launcher.start(ClockIntentPlan.timer(action).toIntent())) {
            ResultDescriptions.successResult(ResultDescriptions.timerSet(action.durationSeconds, action.label))
        } else {
            ResultDescriptions.failureResult(FailureReason.NO_CLOCK_APP)
        }
}
