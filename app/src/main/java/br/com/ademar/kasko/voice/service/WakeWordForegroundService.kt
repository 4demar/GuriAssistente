package br.com.ademar.kasko.voice.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import br.com.ademar.kasko.MainActivity
import br.com.ademar.kasko.R
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.repository.SettingsRepository
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import br.com.ademar.kasko.voice.wakeword.SpeechWakeWordDetector
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Serviço em primeiro plano do tipo `microphone` que mantém o [WakeWordDetector] ativo com o
 * app em segundo plano (3.4), com notificação persistente e ação "Desativar" (3.6).
 *
 * - API 30+: `startForeground` com [ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE];
 *   API 29: `startForeground` sem tipo.
 * - "Desativar": para o detector (libera o microfone de forma síncrona no main thread),
 *   remove a notificação com `STOP_FOREGROUND_REMOVE` e encerra o serviço, tudo no mesmo
 *   `onStartCommand`, bem abaixo de 1 s. Em seguida grava `backgroundListeningEnabled = false`.
 *   A palavra de ativação em si continua habilitada: a ação da notificação desativa a escuta
 *   em segundo plano, que é a opção que a notificação representa (3.4, 3.6).
 * - Detecções em segundo plano: abrir a captura de comando fora da Assistant_Screen está fora
 *   do escopo. O serviço registra a detecção no log e, se o processo não estiver em primeiro
 *   plano, retoma a escuta. Em primeiro plano a Assistant_Screen consome as detecções e
 *   controla pausa e retomada (16.4, 17.7).
 * - `START_NOT_STICKY`: se o sistema matar o processo, o microfone não volta a ser usado sem
 *   uma ação do usuário; o app reinicia o serviço ao ir para segundo plano (17.7).
 *
 * As dependências são injetadas por Hilt a partir das interfaces de domínio; as ligações de
 * [WakeWordDetector] e [SettingsRepository] ficam em `VoiceModule` (9.7) e no módulo de
 * configurações (8.8).
 */
@AndroidEntryPoint
class WakeWordForegroundService : Service() {

    @Inject lateinit var detector: WakeWordDetector

    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var logger: SafeLogger

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var detectionsJob: Job? = null
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE) {
            disableFromNotification()
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        detector.start()
        observeDetections()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        detector.stop()
        detectionsJob = null
        scope.cancel()
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        logger.i(TAG, "Serviço da palavra de ativação encerrado")
        super.onDestroy()
    }

    private fun enterForeground(): Boolean {
        if (inForeground) return true
        ensureChannel(this)
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            inForeground = true
            logger.i(TAG, "Serviço da palavra de ativação em primeiro plano")
            true
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (API 31+) é subclasse de IllegalStateException.
            logger.w(TAG, "Sistema não permitiu iniciar o serviço em primeiro plano", e)
            false
        } catch (e: SecurityException) {
            // API 34+: tipo microphone exige RECORD_AUDIO concedida e app elegível.
            logger.w(TAG, "Sem permissão para o serviço em primeiro plano do microfone", e)
            false
        }
    }

    private fun observeDetections() {
        if (detectionsJob?.isActive == true) return
        detectionsJob = scope.launch {
            detector.detections.collect { phrase ->
                logger.i(TAG, "Frase de ativação detectada pelo serviço: ${phrase.name}")
                if (!isProcessInForeground()) {
                    // Sem captura de comando em segundo plano: volta a escutar.
                    (detector as? SpeechWakeWordDetector)?.resume()
                }
            }
        }
    }

    private fun disableFromNotification() {
        logger.i(TAG, "Escuta em segundo plano desativada pela notificação")
        detector.stop()
        detectionsJob?.cancel()
        detectionsJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        inForeground = false
        // Grava fora do ciclo de vida do serviço para não ser cancelada pelo onDestroy.
        scope.launch(NonCancellable) {
            settingsRepository.setBackgroundListeningEnabled(false)
        }
        stopSelf()
    }

    private fun isProcessInForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disable = PendingIntent.getService(
            this,
            REQUEST_DISABLE,
            Intent(this, WakeWordForegroundService::class.java).setAction(ACTION_DISABLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_wake_word)
            .setContentTitle(getString(R.string.wake_word_notification_title))
            .setContentText(getString(R.string.wake_word_notification_text))
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.wake_word_notification_action_disable), disable)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val ACTION_DISABLE = "br.com.ademar.kasko.action.DISABLE_WAKE_WORD"
        const val CHANNEL_ID = "wake_word_listening"
        const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN_APP = 1
        private const val REQUEST_DISABLE = 2
        private const val TAG = "WakeWordService"

        /** Inicia a escuta em segundo plano. Chamar com `RECORD_AUDIO` concedida (3.7). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, WakeWordForegroundService::class.java),
            )
        }

        /** Para o serviço; `onDestroy` para o detector e remove a notificação (3.6). */
        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordForegroundService::class.java))
        }

        internal fun ensureChannel(context: Context) {
            val channel = NotificationChannelCompat.Builder(
                CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_LOW,
            )
                .setName(context.getString(R.string.wake_word_channel_name))
                .setDescription(context.getString(R.string.wake_word_channel_description))
                .setShowBadge(false)
                .build()
            NotificationManagerCompat.from(context).createNotificationChannel(channel)
        }
    }
}
