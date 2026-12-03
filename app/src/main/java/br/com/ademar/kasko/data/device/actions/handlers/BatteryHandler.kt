package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** 8.5: percentual (0..100) e estado de carga via `BatteryManager` + `ACTION_BATTERY_CHANGED`. */
class BatteryHandler @Inject constructor(
    @ApplicationContext private val context: Context,
) : DeviceActionHandler<DeviceAction.GetBatteryStatus> {

    override suspend fun handle(action: DeviceAction.GetBatteryStatus): DeviceActionResult {
        val capacity = try {
            context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        } catch (_: RuntimeException) {
            null
        }
        // Broadcast "sticky": receiver nulo apenas lê o último valor, sem registrar nada.
        val sticky: Intent? = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: RuntimeException) {
            null
        }
        val battery = BatteryStatusMapper.map(
            capacity = capacity,
            level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
            scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1,
            status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1,
        ) ?: return ResultDescriptions.failureResult(FailureReason.UNKNOWN, "não consegui ler a bateria.")
        return ResultDescriptions.successResult(ResultDescriptions.battery(battery), battery)
    }
}
