package br.com.ademar.kasko.data.device.actions.handlers

import android.app.Activity
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.VerificationModes.times
import androidx.test.espresso.intent.matcher.IntentMatchers.anyIntent
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtraWithKey
import androidx.test.espresso.intent.matcher.IntentMatchers.hasFlag
import androidx.test.espresso.intent.matcher.IntentMatchers.toPackage
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.ademar.kasko.core.log.LogSink
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.data.device.contacts.ContactResolver
import br.com.ademar.kasko.data.device.contacts.ContactSource
import br.com.ademar.kasko.data.device.phone.AndroidPhoneIntents
import br.com.ademar.kasko.data.device.phone.PhoneIntents
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.repository.ConfirmationGateway
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Intents montados pelos handlers de ação (8.7, 8.8, 8.9, 8.11, 8.15, 8.16), verificados com
 * Espresso-Intents. Todo Intent é interceptado por `intending(anyIntent())`, então nenhuma
 * Activity externa é aberta e os testes rodam em qualquer emulador, sem app de relógio,
 * telefone ou WhatsApp instalado.
 *
 * Os handlers iniciam as Activities pelo `ApplicationContext` com `FLAG_ACTIVITY_NEW_TASK`;
 * essa chamada passa pela `Instrumentation` do processo de teste, que o Espresso-Intents monitora.
 *
 * Fora do alcance destes testes (precisam de aparelho real, verificação manual):
 * - o app de relógio realmente criar o alarme/timer (o Intent é interceptado antes);
 * - a ausência real de uma tela de configurações (simulada aqui com [MissingActivitiesContext]);
 * - `installedWhatsAppPackage()` com o WhatsApp instalado (aqui o pacote é fixado em [FixedWhatsAppPhoneIntents]);
 * - a ligação direta `ACTION_CALL` com `CALL_PHONE` concedida (aqui só o discador sem a permissão).
 *
 * **Validates: Requirements 8.7, 8.8, 8.9, 8.11, 8.15, 8.16**
 */
@RunWith(AndroidJUnit4::class)
class DeviceActionIntentsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val launcher = ActivityLauncher(context)

    @Before
    fun setUp() {
        Intents.init()
        intending(anyIntent()).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
    }

    @After
    fun tearDown() {
        Intents.release()
    }

    // ---------- Relógio (8.7) ----------

    @Test
    fun alarme_usa_ACTION_SET_ALARM_com_hora_minuto_e_rotulo(): Unit = runBlocking {
        val result = AlarmHandler(launcher).handle(DeviceAction.SetAlarm(7, 30, "Acordar"))

        assertTrue(result is DeviceActionResult.Success)
        intended(
            allOf(
                hasAction(AlarmClock.ACTION_SET_ALARM),
                hasExtra(AlarmClock.EXTRA_HOUR, 7),
                hasExtra(AlarmClock.EXTRA_MINUTES, 30),
                hasExtra(AlarmClock.EXTRA_MESSAGE, "Acordar"),
                hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        Intents.assertNoUnverifiedIntents()
    }

    @Test
    fun alarme_sem_rotulo_nao_envia_EXTRA_MESSAGE(): Unit = runBlocking {
        AlarmHandler(launcher).handle(DeviceAction.SetAlarm(0, 0, "  "))

        intended(allOf(hasAction(AlarmClock.ACTION_SET_ALARM), not(hasExtraWithKey(AlarmClock.EXTRA_MESSAGE))))
    }

    @Test
    fun timer_usa_ACTION_SET_TIMER_com_duracao_e_SKIP_UI(): Unit = runBlocking {
        val result = TimerHandler(launcher).handle(DeviceAction.SetTimer(300, "Massa"))

        assertTrue(result is DeviceActionResult.Success)
        intended(
            allOf(
                hasAction(AlarmClock.ACTION_SET_TIMER),
                hasExtra(AlarmClock.EXTRA_LENGTH, 300),
                hasExtra(AlarmClock.EXTRA_SKIP_UI, true),
                hasExtra(AlarmClock.EXTRA_MESSAGE, "Massa"),
                hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        Intents.assertNoUnverifiedIntents()
    }

    // ---------- Wi-Fi, Bluetooth e configurações (8.15, 8.16, 8.1) ----------

    @Test
    fun wifi_abre_o_painel_de_internet_sem_alterar_o_estado(): Unit = runBlocking {
        val result = SettingsOpenerHandler(launcher).handle(DeviceAction.OpenWifiPanel)

        assertTrue(result is DeviceActionResult.Success)
        intended(allOf(hasAction(Settings.Panel.ACTION_WIFI), hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK)))
        Intents.assertNoUnverifiedIntents()
    }

    @Test
    fun bluetooth_abre_so_a_tela_de_configuracoes(): Unit = runBlocking {
        val result = SettingsOpenerHandler(launcher).handle(DeviceAction.OpenBluetoothSettings)

        assertTrue(result is DeviceActionResult.Success)
        intended(allOf(hasAction(Settings.ACTION_BLUETOOTH_SETTINGS), hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK)))
        // Nenhum pedido para ligar/desligar o Bluetooth (ACTION_REQUEST_ENABLE etc.).
        Intents.assertNoUnverifiedIntents()
    }

    @Test
    fun bateria_abre_a_economia_de_bateria_quando_disponivel(): Unit = runBlocking {
        val missing = MissingActivitiesContext(context, emptySet())

        SettingsOpenerHandler(ActivityLauncher(missing)).handle(DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY))

        assertEquals(listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS), missing.attempts)
        intended(hasAction(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        Intents.assertNoUnverifiedIntents()
    }

    @Test
    fun bateria_cai_para_uso_de_bateria_e_depois_para_configuracoes_gerais(): Unit = runBlocking {
        val semEconomia = MissingActivitiesContext(context, setOf(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        SettingsOpenerHandler(ActivityLauncher(semEconomia))
            .handle(DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY))

        assertEquals(
            listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY),
            semEconomia.attempts,
        )
        intended(hasAction(Intent.ACTION_POWER_USAGE_SUMMARY))

        val soGerais = MissingActivitiesContext(
            context,
            setOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY),
        )
        val result = SettingsOpenerHandler(ActivityLauncher(soGerais))
            .handle(DeviceAction.OpenSystemSettings(SettingsScreen.BATTERY))

        assertEquals(
            listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_SETTINGS),
            soGerais.attempts,
        )
        intended(hasAction(Settings.ACTION_SETTINGS))
        assertTrue(result is DeviceActionResult.Success)
        assertTrue(result.description, result.description.contains("configurações gerais"))
        Intents.assertNoUnverifiedIntents()
    }

    // ---------- WhatsApp (8.11) ----------

    @Test
    fun whatsapp_abre_wa_me_restrito_ao_pacote(): Unit = runBlocking {
        val phone = FixedWhatsAppPhoneIntents("com.whatsapp", AndroidPhoneIntents(context, launcher))
        val handler = WhatsAppHandler(contactResolver(), phone) { "55" }

        val result = handler.handle(DeviceAction.OpenWhatsAppChat(phoneNumber = "(51) 99999-0000"))

        assertTrue(result.toString(), result is DeviceActionResult.Success)
        intended(
            allOf(
                hasAction(Intent.ACTION_VIEW),
                hasData(Uri.parse("https://wa.me/5551999990000")),
                toPackage("com.whatsapp"),
                hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        Intents.assertNoUnverifiedIntents()
    }

    // ---------- Ligação (8.8, 8.9) ----------

    @Test
    fun sem_CALL_PHONE_abre_o_discador_com_o_numero_e_nao_liga(): Unit = runBlocking {
        val handler = CallHandler(
            resolver = contactResolver(),
            confirmation = ConfirmingGateway,
            permissions = PermissionChecker { false },
            phone = AndroidPhoneIntents(context, launcher),
        )

        val result = handler.handle(DeviceAction.MakeCall(contactName = "Maria", phoneNumber = "51 99999-0000"))

        assertTrue(result.toString(), result is DeviceActionResult.Success)
        assertTrue(result.description, result.description.contains(CallHandler.MISSING_CALL_PERMISSION))
        intended(
            allOf(
                hasAction(Intent.ACTION_DIAL),
                hasData(Uri.fromParts("tel", "51999990000", null)),
                hasFlag(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        intended(hasAction(Intent.ACTION_CALL), times(0))
        Intents.assertNoUnverifiedIntents()
    }

    // ---------- Auxiliares ----------

    private fun contactResolver() = ContactResolver(
        permissions = PermissionChecker { false },
        source = ContactSource { emptyList() },
        logger = SafeLogger(isDebugBuild = true, sink = LogSink { _, _, _, _ -> }),
    )

    /** Simula telas ausentes neste aparelho: lança `ActivityNotFoundException` para [missing]. */
    private class MissingActivitiesContext(base: Context, private val missing: Set<String>) : ContextWrapper(base) {
        val attempts = mutableListOf<String?>()

        override fun startActivity(intent: Intent) {
            attempts += intent.action
            if (intent.action in missing) throw ActivityNotFoundException(intent.action)
            super.startActivity(intent)
        }
    }

    /** Fixa o pacote do WhatsApp como instalado; abrir o link usa a implementação real. */
    private class FixedWhatsAppPhoneIntents(
        private val packageName: String,
        private val real: PhoneIntents,
    ) : PhoneIntents by real {
        override fun installedWhatsAppPackage(): String = packageName
    }

    /** O usuário sempre confirma a ligação. */
    private object ConfirmingGateway : ConfirmationGateway {
        override val pending: StateFlow<PendingConfirmation?> = MutableStateFlow(null)

        override suspend fun requestCallConfirmation(target: CallTarget, timeoutMillis: Long) =
            ConfirmationOutcome.CONFIRMED

        override fun respond(outcome: ConfirmationOutcome) = Unit
    }
}
