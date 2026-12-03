package br.com.ademar.kasko.presentation.permissions

import android.os.Build
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.permission.PermissionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Permissões de runtime sob demanda (Requisito 14; 2.9 e 3.7 usam o resultado de [request]).
 *
 * Divisão de papéis:
 * - Este singleton guarda o estado ([permissions], [rationale]) e conduz o fluxo de [request].
 * - Um [PermissionRequestHost] ligado pela Activity (Activity Result API) abre a caixa de
 *   diálogo do sistema; o resultado volta por [onSystemResult].
 * - A UI observa [rationale] e responde com [onRationaleContinue] ou [onRationaleNotNow].
 *
 * Fluxo de [request] (um pedido por vez, uma permissão por pedido; nada é pedido na abertura):
 * 1. Já concedida ou não aplicável (`POST_NOTIFICATIONS` abaixo do Android 13) -> GRANTED.
 * 2. Negada permanentemente -> PERMANENTLY_DENIED sem pedir de novo; a UI mostra
 *    [permanentlyDeniedMessageRes] e o atalho [appSettingsIntent] (14.4).
 * 3. Publica a explicação (14.2). "Agora não" encerra sem caixa do sistema e devolve o estado
 *    atual (DENIED ou NOT_REQUESTED). "Continuar" abre a caixa do sistema.
 * 4. Grava "já pedida", calcula o novo estado com [PermissionPolicy.statusAfterSystemResult]
 *    e publica em [permissions].
 *
 * Sem host ligado (nenhuma Activity) o pedido termina devolvendo o estado atual.
 * [request] deve ser chamado na thread principal (por exemplo, a partir de `viewModelScope`),
 * porque o host abre a caixa de diálogo do sistema na mesma thread.
 *
 * [refresh] relê todos os estados e é chamado em ON_START pelo observador de ciclo de vida
 * (tarefa 17.7) para refletir concessões e revogações feitas nas configurações (14.9).
 */
@Singleton
class AndroidPermissionManager internal constructor(
    private val checker: PermissionChecker,
    private val flags: PermissionFlagStore,
    private val sdkInt: Int,
) : PermissionManager {

    @Inject
    constructor(checker: PermissionChecker, flags: PermissionFlagStore) :
        this(checker, flags, Build.VERSION.SDK_INT)

    private val lock = Any()
    private val requestMutex = Mutex()

    private var host: PermissionRequestHost? = null
    private var rationaleChoice: CompletableDeferred<Boolean>? = null
    private var systemResult: CompletableDeferred<Boolean>? = null

    private val _permissions = MutableStateFlow(readAll())
    override val permissions: StateFlow<Map<AppPermission, PermissionStatus>> = _permissions.asStateFlow()

    private val _rationale = MutableStateFlow<PermissionRationale?>(null)

    /** Explicação pendente que a UI deve exibir; `null` quando não há nenhuma. */
    val rationale: StateFlow<PermissionRationale?> = _rationale.asStateFlow()

    override suspend fun request(permission: AppPermission): PermissionStatus = requestMutex.withLock {
        val current = readAndPublish(permission)
        if (current == PermissionStatus.GRANTED || current == PermissionStatus.PERMANENTLY_DENIED) {
            return current
        }

        if (!awaitRationaleChoice(permission)) return current

        val activeHost = synchronized(lock) { host } ?: return current
        val manifest = PermissionPolicy.manifestName(permission)
        val rationaleBefore = activeHost.shouldShowRationale(manifest)
        val askedBefore = flags.wasAsked(permission)

        val result = CompletableDeferred<Boolean>()
        synchronized(lock) { systemResult = result }
        val granted = try {
            flags.markAsked(permission)
            activeHost.launch(manifest)
            result.await()
        } finally {
            synchronized(lock) { if (systemResult === result) systemResult = null }
        }

        // Depois de uma recriação, o host atual é o da nova Activity.
        val rationaleAfter = synchronized(lock) { host }?.shouldShowRationale(manifest) ?: false
        val status = PermissionPolicy.statusAfterSystemResult(
            granted = granted || checker.isGranted(manifest),
            rationaleBeforeRequest = rationaleBefore,
            askedBeforeRequest = askedBefore,
            rationaleAfterRequest = rationaleAfter,
        )
        flags.setPermanentlyDenied(permission, status == PermissionStatus.PERMANENTLY_DENIED)
        publish(permission, status)
        status
    }

    override fun refresh() {
        _permissions.value = readAll()
    }

    /** "Continuar" na explicação: segue para a caixa de diálogo do sistema. */
    fun onRationaleContinue() = completeRationale(true)

    /** "Agora não" na explicação: nada é pedido e o recurso não é executado. */
    fun onRationaleNotNow() = completeRationale(false)

    /** Resposta da caixa de diálogo do sistema, entregue pelo host. */
    fun onSystemResult(granted: Boolean) {
        val pending = synchronized(lock) { systemResult }
        // Sem pedido ativo (por exemplo, depois da morte do processo): só relê os estados.
        if (pending == null || !pending.complete(granted)) refresh()
    }

    fun attachHost(newHost: PermissionRequestHost) {
        synchronized(lock) { host = newHost }
        refresh()
    }

    /**
     * Desliga o host. Em recriação (`finishing = false`) o pedido em curso continua e o
     * resultado chega ao host da nova Activity. Ao encerrar a Activity, explicação e pedido
     * pendentes terminam como recusados.
     */
    fun detachHost(oldHost: PermissionRequestHost, finishing: Boolean) {
        val (choice, result) = synchronized(lock) {
            if (host === oldHost) host = null
            if (!finishing || host != null) return
            rationaleChoice to systemResult
        }
        choice?.complete(false)
        result?.complete(false)
    }

    private suspend fun awaitRationaleChoice(permission: AppPermission): Boolean {
        val choice = CompletableDeferred<Boolean>()
        synchronized(lock) { rationaleChoice = choice }
        _rationale.value = PermissionRationale.of(permission)
        return try {
            choice.await()
        } finally {
            synchronized(lock) { if (rationaleChoice === choice) rationaleChoice = null }
            _rationale.value = null
        }
    }

    private fun completeRationale(proceed: Boolean) {
        val choice = synchronized(lock) { rationaleChoice } ?: return
        choice.complete(proceed)
    }

    private fun readAll(): Map<AppPermission, PermissionStatus> =
        AppPermission.entries.associateWith(::read)

    private fun readAndPublish(permission: AppPermission): PermissionStatus =
        read(permission).also { publish(permission, it) }

    private fun publish(permission: AppPermission, status: PermissionStatus) {
        _permissions.update { it + (permission to status) }
    }

    private fun read(permission: AppPermission): PermissionStatus {
        val applicable = PermissionPolicy.isApplicable(permission, sdkInt)
        if (!applicable) return PermissionStatus.GRANTED
        val manifest = PermissionPolicy.manifestName(permission)
        val granted = checker.isGranted(manifest)
        val rationale = if (granted) null else synchronized(lock) { host }?.shouldShowRationale(manifest)
        // Concedida, ou o sistema volta a aceitar o pedido (revogada nas configurações): limpa a marca.
        if (granted || rationale == true) flags.setPermanentlyDenied(permission, false)
        return PermissionPolicy.currentStatus(
            applicable = true,
            granted = granted,
            askedBefore = flags.wasAsked(permission),
            markedPermanentlyDenied = flags.isPermanentlyDenied(permission),
            shouldShowRationale = rationale,
        )
    }
}
