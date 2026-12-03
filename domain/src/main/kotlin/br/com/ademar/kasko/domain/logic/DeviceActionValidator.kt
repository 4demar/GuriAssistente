package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FailureReason

/** Resultado da validação de parâmetros de uma [DeviceAction] (8.7, 8.20). */
sealed interface ValidationResult {
    data object Valid : ValidationResult

    /**
     * Parâmetro ausente ou fora dos limites.
     * [parameter] usa o nome do parâmetro nas Tool_Definitions (ex.: `hour`, `duration_seconds`).
     * [reason] é [FailureReason.MISSING_PARAMETER] ou [FailureReason.INVALID_PARAMETER].
     */
    data class Invalid(val parameter: String, val reason: FailureReason) : ValidationResult
}

/** Valida os limites de parâmetros antes do despacho da ação (Kotlin puro). */
object DeviceActionValidator {
    val HOUR_RANGE = 0..23
    val MINUTE_RANGE = 0..59
    const val MIN_DURATION_SECONDS = 1
    const val MAX_DURATION_SECONDS = 86_400
    const val MAX_LABEL_LENGTH = 100

    const val PARAM_APP_NAME = "app_name"
    const val PARAM_HOUR = "hour"
    const val PARAM_MINUTE = "minute"
    const val PARAM_DURATION = "duration_seconds"
    const val PARAM_LABEL = "label"

    /** Usado quando nem `contact_name` nem `phone_number` foram informados. */
    const val PARAM_CONTACT = "contact_name"

    fun validate(action: DeviceAction): ValidationResult = when (action) {
        is DeviceAction.OpenApp ->
            if (action.appName.isBlank()) missing(PARAM_APP_NAME) else ValidationResult.Valid

        is DeviceAction.SetAlarm -> when {
            action.hour !in HOUR_RANGE -> invalid(PARAM_HOUR)
            action.minute !in MINUTE_RANGE -> invalid(PARAM_MINUTE)
            !labelOk(action.label) -> invalid(PARAM_LABEL)
            else -> ValidationResult.Valid
        }

        is DeviceAction.SetTimer -> when {
            action.durationSeconds !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS -> invalid(PARAM_DURATION)
            !labelOk(action.label) -> invalid(PARAM_LABEL)
            else -> ValidationResult.Valid
        }

        is DeviceAction.MakeCall -> contactOrNumber(action.contactName, action.phoneNumber)
        is DeviceAction.OpenWhatsAppChat -> contactOrNumber(action.contactName, action.phoneNumber)

        DeviceAction.GetBatteryStatus,
        DeviceAction.GetNetworkStatus,
        DeviceAction.GetCurrentDateTime,
        DeviceAction.OpenWifiPanel,
        DeviceAction.OpenBluetoothSettings,
        is DeviceAction.SetFlashlight,
        is DeviceAction.OpenSystemSettings,
        -> ValidationResult.Valid
    }

    private fun labelOk(label: String?): Boolean = label == null || label.length <= MAX_LABEL_LENGTH

    private fun contactOrNumber(contactName: String?, phoneNumber: String?): ValidationResult =
        if (contactName.isNullOrBlank() && phoneNumber.isNullOrBlank()) missing(PARAM_CONTACT) else ValidationResult.Valid

    private fun missing(parameter: String) = ValidationResult.Invalid(parameter, FailureReason.MISSING_PARAMETER)
    private fun invalid(parameter: String) = ValidationResult.Invalid(parameter, FailureReason.INVALID_PARAMETER)
}
