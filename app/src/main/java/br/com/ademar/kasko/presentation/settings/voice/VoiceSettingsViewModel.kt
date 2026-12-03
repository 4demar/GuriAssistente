package br.com.ademar.kasko.presentation.settings.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.permission.PermissionStatus
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SetBackgroundListeningUseCase
import br.com.ademar.kasko.domain.usecase.SetWakeWordEnabledUseCase
import br.com.ademar.kasko.voice.service.WakeWordServiceController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tela de configurações de voz (Requisito 3.4–3.7, 14.1). Expõe só [state] somente leitura (17.5).
 *
 * - Ligar a palavra de ativação pede `RECORD_AUDIO`; só com GRANTED grava `true` (3.7).
 * - Ligar a escuta em segundo plano pede `RECORD_AUDIO` e depois `POST_NOTIFICATIONS` (o
 *   [PermissionManager] devolve GRANTED abaixo do Android 13), grava `true` e inicia o serviço
 *   se a palavra de ativação também estiver ligada (3.4).
 * - Desligar a escuta grava `false` e para o serviço; desligar a palavra de ativação também
 *   desliga a escuta e para o serviço (3.6).
 * - Um pedido por vez: alternâncias com [VoiceSettingsUiState.busy] são ignoradas.
 */
@HiltViewModel
class VoiceSettingsViewModel @Inject constructor(
    observeSettings: ObserveSettingsUseCase,
    private val setWakeWordEnabled: SetWakeWordEnabledUseCase,
    private val setBackgroundListening: SetBackgroundListeningUseCase,
    private val permissionManager: PermissionManager,
    private val serviceController: WakeWordServiceController,
) : ViewModel() {

    private val _state = MutableStateFlow(VoiceSettingsUiState())
    val state: StateFlow<VoiceSettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            observeSettings().collect { settings ->
                _state.update {
                    it.copy(
                        wakeWordEnabled = settings.wakeWordEnabled,
                        backgroundListeningEnabled = settings.backgroundListeningEnabled,
                    )
                }
            }
        }
    }

    fun onWakeWordToggled(enabled: Boolean) {
        val current = _state.value
        if (current.busy || current.wakeWordEnabled == enabled) return
        runBusy {
            if (enabled) {
                if (!ensureGranted(AppPermission.RECORD_AUDIO, VoiceSettingsMessage.MICROPHONE_REQUIRED)) return@runBusy
                setWakeWordEnabled(true)
                if (current.backgroundListeningEnabled) serviceController.start()
            } else {
                setWakeWordEnabled(false)
                if (current.backgroundListeningEnabled) {
                    setBackgroundListening(false)
                    serviceController.stop()
                }
            }
        }
    }

    fun onBackgroundListeningToggled(enabled: Boolean) {
        val current = _state.value
        if (current.busy || current.backgroundListeningEnabled == enabled) return
        runBusy {
            if (enabled) {
                if (!ensureGranted(AppPermission.RECORD_AUDIO, VoiceSettingsMessage.MICROPHONE_REQUIRED)) return@runBusy
                if (!ensureGranted(AppPermission.POST_NOTIFICATIONS, VoiceSettingsMessage.NOTIFICATIONS_REQUIRED)) {
                    return@runBusy
                }
                setBackgroundListening(true)
                if (current.wakeWordEnabled) serviceController.start()
            } else {
                setBackgroundListening(false)
                serviceController.stop()
            }
        }
    }

    fun onMessageShown() {
        _state.update { it.copy(message = null) }
    }

    fun onPermanentlyDeniedShown() {
        _state.update { it.copy(permanentlyDeniedPermission = null) }
    }

    /** Pede [permission]; sem GRANTED, mostra [deniedMessage] e, se negada de vez, o atalho (14.4). */
    private suspend fun ensureGranted(permission: AppPermission, deniedMessage: VoiceSettingsMessage): Boolean {
        val status = permissionManager.request(permission)
        if (status == PermissionStatus.GRANTED) return true
        _state.update {
            it.copy(
                message = deniedMessage,
                permanentlyDeniedPermission = permission.takeIf { status == PermissionStatus.PERMANENTLY_DENIED },
            )
        }
        return false
    }

    private fun runBusy(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = VoiceSettingsMessage.OPERATION_FAILED) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}
