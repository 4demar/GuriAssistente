package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.FallbackCause
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Máquina de estados pura para o Assistant_Mode e o Fallback_Notice (6.6, 6.8, 6.9, 6.11, 6.12, 6.15).
 *
 * Regras:
 * - `noticePending` só vira `true` na transição `ONLINE_CLOUD → OFFLINE_EDGE` causada por Fallback_Trigger.
 *   Novos triggers no mesmo período `OFFLINE_EDGE` não religam o aviso.
 * - [consumeNotice] devolve `true` uma única vez por período iniciado por fallback.
 * - [onCloudSuccess] leva a `ONLINE_CLOUD` e encerra o período (descarta aviso pendente).
 * - Forced_Offline_Mode ativo: modo fixo em `OFFLINE_EDGE`, `noticePending = false`; eventos de nuvem são
 *   ignorados (o repositório não chama a nuvem nesse estado).
 * - Ao desativar o Forced_Offline_Mode, o modo permanece `OFFLINE_EDGE` sem aviso pendente: o último roteamento
 *   foi local e o próximo pedido tenta a nuvem (6.10); um sucesso leva a `ONLINE_CLOUD` (6.11) e uma falha
 *   não gera aviso, porque o período offline não foi iniciado por fallback.
 *
 * As chamadas são serializadas pelo `Mutex` do repositório; ainda assim o estado composto é protegido por
 * um lock para permanecer consistente se for acessado de outras threads.
 */
class FallbackPolicy(initial: AssistantMode) {

    private val lock = Any()
    private val _mode = MutableStateFlow(initial)
    private var noticePending = false
    private var forcedOffline = false

    val mode: StateFlow<AssistantMode> = _mode.asStateFlow()

    fun onForcedOffline(enabled: Boolean) = synchronized(lock) {
        forcedOffline = enabled
        noticePending = false
        if (enabled) _mode.value = AssistantMode.OFFLINE_EDGE
    }

    /** OFFLINE_EDGE → ONLINE_CLOUD; encerra o período offline. */
    fun onCloudSuccess() = synchronized(lock) {
        if (forcedOffline) return@synchronized
        noticePending = false
        _mode.value = AssistantMode.ONLINE_CLOUD
    }

    /** ONLINE_CLOUD → OFFLINE_EDGE com aviso pendente; em OFFLINE_EDGE não religa o aviso. */
    @Suppress("UNUSED_PARAMETER")
    fun onFallbackTrigger(cause: FallbackCause) = synchronized(lock) {
        if (forcedOffline) return@synchronized
        if (_mode.value == AssistantMode.ONLINE_CLOUD) {
            _mode.value = AssistantMode.OFFLINE_EDGE
            noticePending = true
        }
    }

    /** Rota local sem tentativa de nuvem (ex.: consentimento recusado): OFFLINE_EDGE sem aviso. */
    fun onLocalWithoutCloudAttempt() = synchronized(lock) {
        _mode.value = AssistantMode.OFFLINE_EDGE
    }

    /** `true` apenas na primeira chamada após um período iniciado por fallback. */
    fun consumeNotice(): Boolean = synchronized(lock) {
        val pending = noticePending
        noticePending = false
        pending
    }
}
