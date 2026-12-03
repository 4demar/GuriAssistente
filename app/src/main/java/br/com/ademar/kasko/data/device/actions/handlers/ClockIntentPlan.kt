package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Intent
import android.provider.AlarmClock
import br.com.ademar.kasko.domain.model.DeviceAction

/**
 * Intent de relógio descrito como dados (ação + extras), sem instanciar classes do SDK.
 * As constantes de [AlarmClock] são inlinadas na compilação, então roda em testes na JVM.
 */
data class ClockIntentSpec(val action: String, val extras: Map<String, Any>) {

    fun toIntent(): Intent = Intent(action).apply {
        // Qualificado: dentro de apply, `extras` seria Intent.getExtras().
        this@ClockIntentSpec.extras.forEach { (key, value) ->
            when (value) {
                is Int -> putExtra(key, value)
                is Boolean -> putExtra(key, value)
                is String -> putExtra(key, value)
                else -> error("Tipo de extra não suportado: ${value::class.java.name}")
            }
        }
    }
}

/**
 * 8.7: `ACTION_SET_ALARM` com hora, minuto e rótulo; `ACTION_SET_TIMER` com duração e rótulo.
 * Os limites (hora 0..23, minuto 0..59, duração 1..86400 s, rótulo até 100 caracteres) já foram
 * validados pelo executor antes do despacho. Rótulo nulo ou em branco não gera `EXTRA_MESSAGE`.
 */
object ClockIntentPlan {

    fun alarm(action: DeviceAction.SetAlarm): ClockIntentSpec = ClockIntentSpec(
        action = AlarmClock.ACTION_SET_ALARM,
        extras = buildMap {
            put(AlarmClock.EXTRA_HOUR, action.hour)
            put(AlarmClock.EXTRA_MINUTES, action.minute)
            label(action.label)?.let { put(AlarmClock.EXTRA_MESSAGE, it) }
        },
    )

    fun timer(action: DeviceAction.SetTimer): ClockIntentSpec = ClockIntentSpec(
        action = AlarmClock.ACTION_SET_TIMER,
        extras = buildMap {
            put(AlarmClock.EXTRA_LENGTH, action.durationSeconds)
            label(action.label)?.let { put(AlarmClock.EXTRA_MESSAGE, it) }
            // Inicia o timer sem abrir a tela do relógio (design: tabela de handlers).
            put(AlarmClock.EXTRA_SKIP_UI, true)
        },
    )

    private fun label(label: String?): String? = label?.trim()?.takeIf { it.isNotEmpty() }
}
