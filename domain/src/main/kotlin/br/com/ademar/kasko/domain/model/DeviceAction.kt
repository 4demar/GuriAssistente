package br.com.ademar.kasko.domain.model

/** As 12 Device_Actions suportadas (8.1); `toolName` é o nome da função no Function Calling. */
sealed interface DeviceAction {
    val toolName: String

    data class OpenApp(val appName: String) : DeviceAction {
        override val toolName = "open_app"
    }

    data object GetBatteryStatus : DeviceAction {
        override val toolName = "get_battery_status"
    }

    data object GetNetworkStatus : DeviceAction {
        override val toolName = "get_network_status"
    }

    data object GetCurrentDateTime : DeviceAction {
        override val toolName = "get_current_datetime"
    }

    data class SetAlarm(val hour: Int, val minute: Int, val label: String? = null) : DeviceAction {
        override val toolName = "set_alarm"
    }

    data class SetTimer(val durationSeconds: Int, val label: String? = null) : DeviceAction {
        override val toolName = "set_timer"
    }

    data class MakeCall(val contactName: String? = null, val phoneNumber: String? = null) : DeviceAction {
        override val toolName = "make_call"
    }

    data class OpenWhatsAppChat(val contactName: String? = null, val phoneNumber: String? = null) : DeviceAction {
        override val toolName = "open_whatsapp_chat"
    }

    data class SetFlashlight(val on: Boolean) : DeviceAction {
        override val toolName = "set_flashlight"
    }

    data object OpenWifiPanel : DeviceAction {
        override val toolName = "open_wifi_panel"
    }

    data object OpenBluetoothSettings : DeviceAction {
        override val toolName = "open_bluetooth_settings"
    }

    data class OpenSystemSettings(val screen: SettingsScreen) : DeviceAction {
        override val toolName = "open_system_settings"
    }
}

enum class SettingsScreen { GENERAL, DISPLAY, SOUND, BATTERY, STORAGE, APPS, LOCATION }

sealed interface DeviceActionResult {
    val success: Boolean

    /** Não vazia, com no máximo 500 caracteres (8.17). */
    val description: String

    data class Success(override val description: String, val data: ActionData? = null) : DeviceActionResult {
        override val success = true
    }

    data class Failure(override val description: String, val reason: FailureReason) : DeviceActionResult {
        override val success = false
    }

    data class Candidates(override val description: String, val options: List<Candidate>) : DeviceActionResult {
        override val success = false
    }
}

sealed interface ActionData {
    /** `percent` em 0..100. */
    data class Battery(val percent: Int, val charging: ChargingState) : ActionData
    data class Network(val type: NetworkType, val validated: Boolean) : ActionData
    data class DateTime(
        val day: Int,
        val month: Int,
        val year: Int,
        val dayOfWeek: String,
        val hour: Int,
        val minute: Int,
    ) : ActionData
    data class Flashlight(val on: Boolean) : ActionData
}

enum class ChargingState { CHARGING, NOT_CHARGING, FULL }

enum class NetworkType { WIFI, CELLULAR, NONE }

/** `validated` é sempre false quando `type` é NONE (8.6). */
data class NetworkStatus(val type: NetworkType, val validated: Boolean)

data class Candidate(val label: String, val phoneNumber: String? = null)

enum class FailureReason {
    APP_NOT_FOUND, INVALID_PARAMETER, MISSING_PARAMETER, NO_CLOCK_APP, CONTACTS_PERMISSION_DENIED,
    CONTACT_NOT_FOUND, WHATSAPP_NOT_INSTALLED, NO_FLASH, CAMERA_IN_USE, CALL_CANCELLED,
    UNSUPPORTED_FUNCTION, INVALID_NUMBER, UNKNOWN,
}

data class InstalledApp(val label: String, val packageName: String)

data class CallTarget(val displayName: String?, val number: String)

data class PendingConfirmation(val target: CallTarget, val deadlineMillis: Long)
