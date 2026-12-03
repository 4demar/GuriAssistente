package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.ChargingState
import kotlin.math.roundToInt

/**
 * Converte as leituras do Android em [ActionData.Battery] (8.5), sem depender do SDK.
 *
 * - `capacity`: `BatteryManager.BATTERY_PROPERTY_CAPACITY` (`Integer.MIN_VALUE` ou 0 quando
 *   não suportado em alguns aparelhos), ou null se não lido.
 * - `level`/`scale`/`status`: extras de `ACTION_BATTERY_CHANGED` (-1 quando ausentes).
 */
object BatteryStatusMapper {
    /** Valores de `BatteryManager.BATTERY_STATUS_*`. */
    const val STATUS_CHARGING = 2
    const val STATUS_FULL = 5

    fun map(capacity: Int?, level: Int, scale: Int, status: Int): ActionData.Battery? {
        val percent = percent(capacity, level, scale) ?: return null
        return ActionData.Battery(percent, chargingState(status))
    }

    /**
     * Preferência: capacidade de 1 a 100; depois `level/scale` arredondado; por fim
     * capacidade 0 (sem `level/scale` para desempatar). Sempre em 0..100.
     */
    fun percent(capacity: Int?, level: Int, scale: Int): Int? = when {
        capacity != null && capacity in 1..100 -> capacity
        level >= 0 && scale > 0 -> (level * 100.0 / scale).roundToInt().coerceIn(0, 100)
        capacity == 0 -> 0
        else -> null
    }

    fun chargingState(status: Int): ChargingState = when (status) {
        STATUS_CHARGING -> ChargingState.CHARGING
        STATUS_FULL -> ChargingState.FULL
        else -> ChargingState.NOT_CHARGING
    }
}
