package br.com.ademar.kasko.presentation.lifecycle

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.repository.SettingsRepository
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import br.com.ademar.kasko.voice.service.WakeWordServiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observador do ciclo de vida do processo (`ProcessLifecycleOwner`), registrado na
 * `KaskoApplication` (14.9, 3.1, 3.4).
 *
 * - ON_START: relê as permissões ([PermissionManager.refresh]), para refletir concessões ou
 *   revogações feitas nas configurações do sistema, e retoma a palavra de ativação se ligada.
 *   Com a escuta em segundo plano ligada, inicia também o `WakeWordForegroundService` ainda em
 *   primeiro plano, pois o Android 12+ não permite iniciá-lo depois que o app vai para o fundo.
 * - ON_STOP: sem a escuta em segundo plano, para o detector e libera o microfone; com ela, o
 *   serviço já está rodando e mantém o microfone.
 *
 * Com a escuta em segundo plano ligada o serviço também continua rodando em primeiro plano: ele
 * e a Assistant_Screen compartilham o mesmo detector, e parar o serviço ao voltar ao app
 * pararia o detector logo depois de retomado (o `onDestroy` do serviço chama `stop()`).
 */
@Singleton
class AppLifecycleObserver @Inject constructor(
    private val permissionManager: PermissionManager,
    private val settings: SettingsRepository,
    private val wakeWord: WakeWordDetector,
    private val serviceController: WakeWordServiceController,
) : DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var transition: Job? = null

    override fun onStart(owner: LifecycleOwner) {
        permissionManager.refresh()
        runTransition {
            val snapshot = settings.settings.first()
            if (!snapshot.wakeWordEnabled) return@runTransition
            if (snapshot.backgroundListeningEnabled) serviceController.start()
            // Idempotente: se o serviço ou a tela já iniciaram o detector, nada muda.
            wakeWord.start()
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        runTransition {
            val snapshot = settings.settings.first()
            // O serviço já foi iniciado no ON_START: aqui o processo está em segundo plano e o
            // Android 12+ não permite iniciar serviço em primeiro plano. Ele só continua rodando.
            if (!(snapshot.wakeWordEnabled && snapshot.backgroundListeningEnabled)) wakeWord.stop()
        }
    }

    /** Uma transição por vez: a mais recente cancela a anterior ainda em andamento. */
    private fun runTransition(block: suspend () -> Unit) {
        transition?.cancel()
        transition = scope.launch { runCatching { block() } }
    }
}
