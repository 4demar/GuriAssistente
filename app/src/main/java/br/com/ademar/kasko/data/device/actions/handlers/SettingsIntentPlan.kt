package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Intent
import android.provider.Settings
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen

/**
 * Ações de Intent (strings, sem instanciar classes do SDK) para cada ação de configurações,
 * em ordem de tentativa (8.15, 8.16, 8.1). As constantes do SDK são inlinadas na compilação,
 * então este objeto roda em testes na JVM.
 */
object SettingsIntentPlan {

    const val GENERAL = Settings.ACTION_SETTINGS

    /** Lista não vazia de ações a tentar, ou null se [action] não for de configurações. */
    fun actionsFor(action: DeviceAction): List<String>? = when (action) {
        // Painel disponível desde o Android 10; a tela completa de Wi-Fi é só rede de segurança.
        DeviceAction.OpenWifiPanel -> listOf(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
        // Só abre a tela; nunca liga ou desliga o Bluetooth (8.16).
        DeviceAction.OpenBluetoothSettings -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
        is DeviceAction.OpenSystemSettings -> actionsFor(action.screen)
        else -> null
    }

    /** Tela pedida primeiro; configurações gerais por último como fallback. */
    fun actionsFor(screen: SettingsScreen): List<String> = when (screen) {
        SettingsScreen.GENERAL -> listOf(GENERAL)
        SettingsScreen.DISPLAY -> listOf(Settings.ACTION_DISPLAY_SETTINGS, GENERAL)
        SettingsScreen.SOUND -> listOf(Settings.ACTION_SOUND_SETTINGS, GENERAL)
        SettingsScreen.BATTERY ->
            listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY, GENERAL)
        SettingsScreen.STORAGE -> listOf(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, GENERAL)
        SettingsScreen.APPS -> listOf(Settings.ACTION_APPLICATION_SETTINGS, GENERAL)
        SettingsScreen.LOCATION -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS, GENERAL)
    }

    /**
     * Descrição após abrir [launchedAction]. Se só as configurações gerais abriram no lugar
     * de uma tela específica, a descrição diz isso em vez de afirmar que a tela pedida abriu.
     */
    fun successDescription(action: DeviceAction, launchedAction: String): String {
        val fellBackToGeneral = launchedAction == GENERAL &&
            !(action is DeviceAction.OpenSystemSettings && action.screen == SettingsScreen.GENERAL)
        return if (fellBackToGeneral) {
            ResultDescriptions.sanitize(
                "A tela pedida não está disponível neste celular, então abri as configurações gerais.",
            )
        } else {
            ResultDescriptions.success(action)
        }
    }
}
