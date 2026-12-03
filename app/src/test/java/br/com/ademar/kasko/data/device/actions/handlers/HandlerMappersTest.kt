package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.ChargingState
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.InstalledApp
import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.model.SettingsScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class BatteryStatusMapperTest {

    @Test
    fun `usa a capacidade quando valida`() {
        assertEquals(ActionData.Battery(87, ChargingState.CHARGING), BatteryStatusMapper.map(87, 50, 100, 2))
    }

    @Test
    fun `capacidade nao suportada usa level e scale arredondado`() {
        assertEquals(67, BatteryStatusMapper.percent(Int.MIN_VALUE, 2, 3))
        assertEquals(67, BatteryStatusMapper.percent(0, 134, 200))
        assertEquals(100, BatteryStatusMapper.percent(null, 300, 200))
    }

    @Test
    fun `capacidade zero sem level vale zero e sem leitura nenhuma e null`() {
        assertEquals(0, BatteryStatusMapper.percent(0, -1, -1))
        assertNull(BatteryStatusMapper.map(null, -1, -1, -1))
        assertNull(BatteryStatusMapper.map(Int.MIN_VALUE, 10, 0, 2))
    }

    @Test
    fun `estado de carga`() {
        assertEquals(ChargingState.CHARGING, BatteryStatusMapper.chargingState(2))
        assertEquals(ChargingState.FULL, BatteryStatusMapper.chargingState(5))
        listOf(-1, 1, 3, 4).forEach { assertEquals(ChargingState.NOT_CHARGING, BatteryStatusMapper.chargingState(it)) }
    }

    @Test
    fun `percentual sempre entre 0 e 100`() {
        for (level in -1..250 step 7) for (scale in listOf(-1, 0, 1, 50, 100, 255)) {
            for (cap in listOf(null, Int.MIN_VALUE, -5, 0, 1, 100, 101)) {
                val p = BatteryStatusMapper.percent(cap, level, scale) ?: continue
                assertTrue(p in 0..100, "cap=$cap level=$level scale=$scale -> $p")
            }
        }
    }
}

class NetworkDataMapperTest {

    @Test
    fun `copia tipo e validacao`() {
        assertEquals(ActionData.Network(NetworkType.WIFI, true), NetworkDataMapper.map(NetworkStatus(NetworkType.WIFI, true)))
        assertEquals(
            ActionData.Network(NetworkType.CELLULAR, false),
            NetworkDataMapper.map(NetworkStatus(NetworkType.CELLULAR, false)),
        )
    }

    @Test
    fun `NONE nunca validada`() {
        assertEquals(ActionData.Network(NetworkType.NONE, false), NetworkDataMapper.map(NetworkStatus(NetworkType.NONE, true)))
    }
}

class DateTimeMapperTest {

    @Test
    fun `monta data e hora com dia da semana em pt-BR`() {
        // 2025-03-15 foi um sábado.
        val data = DateTimeMapper.map(LocalDateTime.of(2025, 3, 15, 7, 5))
        assertEquals(ActionData.DateTime(15, 3, 2025, "sábado", 7, 5), data)
    }

    @Test
    fun `todos os dias da semana`() {
        // 2024-01-01 foi uma segunda-feira.
        val expected = listOf(
            "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo",
        )
        expected.forEachIndexed { i, name ->
            assertEquals(name, DateTimeMapper.map(LocalDateTime.of(2024, 1, 1 + i, 23, 59)).dayOfWeek)
        }
    }
}

class SettingsIntentPlanTest {

    private val general = "android.settings.SETTINGS"

    @Test
    fun `wifi abre o painel primeiro`() {
        assertEquals(
            listOf("android.settings.panel.action.WIFI", "android.settings.WIFI_SETTINGS"),
            SettingsIntentPlan.actionsFor(DeviceAction.OpenWifiPanel),
        )
    }

    @Test
    fun `bluetooth abre so a tela de configuracoes`() {
        assertEquals(
            listOf("android.settings.BLUETOOTH_SETTINGS"),
            SettingsIntentPlan.actionsFor(DeviceAction.OpenBluetoothSettings),
        )
    }

    @Test
    fun `bateria tem fallback para uso de energia e depois gerais`() {
        assertEquals(
            listOf("android.settings.BATTERY_SAVER_SETTINGS", "android.intent.action.POWER_USAGE_SUMMARY", general),
            SettingsIntentPlan.actionsFor(SettingsScreen.BATTERY),
        )
    }

    @Test
    fun `cada tela comeca pela acao especifica e termina nas gerais`() {
        val first = mapOf(
            SettingsScreen.GENERAL to general,
            SettingsScreen.DISPLAY to "android.settings.DISPLAY_SETTINGS",
            SettingsScreen.SOUND to "android.settings.SOUND_SETTINGS",
            SettingsScreen.BATTERY to "android.settings.BATTERY_SAVER_SETTINGS",
            SettingsScreen.STORAGE to "android.settings.INTERNAL_STORAGE_SETTINGS",
            SettingsScreen.APPS to "android.settings.APPLICATION_SETTINGS",
            SettingsScreen.LOCATION to "android.settings.LOCATION_SOURCE_SETTINGS",
        )
        SettingsScreen.entries.forEach { screen ->
            val actions = SettingsIntentPlan.actionsFor(DeviceAction.OpenSystemSettings(screen))!!
            assertEquals(first.getValue(screen), actions.first(), "$screen")
            assertEquals(general, actions.last(), "$screen")
        }
    }

    @Test
    fun `acao que nao e de configuracoes devolve null`() {
        assertNull(SettingsIntentPlan.actionsFor(DeviceAction.GetBatteryStatus))
    }

    @Test
    fun `descricao avisa quando caiu nas configuracoes gerais`() {
        val battery = DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY)
        assertEquals(
            "Abri as configurações de bateria.",
            SettingsIntentPlan.successDescription(battery, "android.intent.action.POWER_USAGE_SUMMARY"),
        )
        assertTrue(SettingsIntentPlan.successDescription(battery, general).contains("configurações gerais"))
        assertEquals(
            "Abri as configurações.",
            SettingsIntentPlan.successDescription(DeviceAction.OpenSystemSettings(SettingsScreen.GENERAL), general),
        )
    }
}

class IntentFallbackTest {

    @Test
    fun `devolve o primeiro que abriu e para de tentar`() {
        val tried = mutableListOf<String>()
        val index = IntentFallback.firstSuccessfulIndex(listOf("a", "b", "c")) { tried += it; it == "b" }
        assertEquals(1, index)
        assertEquals(listOf("a", "b"), tried)
    }

    @Test
    fun `nenhum abriu devolve null`() {
        assertNull(IntentFallback.firstSuccessfulIndex(listOf("a", "b")) { false })
    }
}

class InstalledAppsMapperTest {

    @Test
    fun `apara rotulos, descarta vazios e duplicatas`() {
        val apps = listOf(
            InstalledApp(" Spotify ", "com.spotify.music"),
            InstalledApp("Spotify", "com.spotify.music"),
            InstalledApp("  ", "com.vazio"),
            InstalledApp("Sem pacote", ""),
            InstalledApp("Câmera", "com.sec.camera"),
        )
        assertEquals(
            listOf(InstalledApp("Spotify", "com.spotify.music"), InstalledApp("Câmera", "com.sec.camera")),
            InstalledAppsMapper.normalize(apps),
        )
    }
}
