package br.com.ademar.kasko.presentation.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.VoiceState
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.permission.PermissionStatus
import br.com.ademar.kasko.domain.repository.ConfirmationGateway
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import br.com.ademar.kasko.domain.usecase.AcceptPrivacyNoticeUseCase
import br.com.ademar.kasko.domain.usecase.ObserveAssistantModeUseCase
import br.com.ademar.kasko.domain.usecase.ObserveConversationUseCase
import br.com.ademar.kasko.domain.usecase.ObserveLocalModelLoadingUseCase
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SendMessageUseCase
import br.com.ademar.kasko.domain.voice.SttEngine
import br.com.ademar.kasko.domain.voice.SttErrorType
import br.com.ademar.kasko.domain.voice.SttEvent
import br.com.ademar.kasko.domain.voice.TtsEngine
import br.com.ademar.kasko.domain.voice.TtsInitResult
import br.com.ademar.kasko.domain.voice.TtsState
import br.com.ademar.kasko.domain.voice.WakeWordControl
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Orquestra STT → [SendMessageUseCase] → [TtsEngine] na tela do assistente. Expõe só [state]
 * somente leitura (17.5). Todo o estado mutável é tocado apenas no main thread (viewModelScope).
 *
 * - `voiceState` é derivado: LISTENING (captura ativa) > SPEAKING (TTS falando) >
 *   LOADING_MODEL (modelo local carregando, acima de PROCESSING, 7.3) > PROCESSING (pedido em
 *   andamento) > IDLE.
 * - Resultado final do STT: o texto aparado não vazio é enviado uma única vez por captura (2.2);
 *   final vazio ou erro → [AssistantMessage.NOT_UNDERSTOOD] e volta a IDLE (2.4). O parcial fica
 *   em `partialTranscript` só durante a captura (2.3).
 * - Barge-in: [onScreenTouched] chama `tts.stop()` (4.5); microfone e palavra de ativação chamam
 *   `tts.stop()` e depois `stt.start()` (4.6).
 * - [AssistantReply.Empty] e textos em branco nunca são falados (4.8); avisos da resposta viram
 *   mensagem/atalho via [toEffects].
 * - Palavra de ativação: com `wakeWordEnabled`, o detector é iniciado; cada detecção inicia uma
 *   captura com `completeSilenceMillis` = 5 s e um timer de 5 s sem fala (3.8). Se o detector
 *   implementar [WakeWordControl], ele é pausado durante qualquer captura e retomado ao fim.
 * - Microfone: sem reconhecimento (ou OFFLINE_EDGE sem reconhecimento no dispositivo) fica
 *   desabilitado com foco no texto (2.5). Permissão negada → mensagem e foco no texto, botão
 *   habilitado para nova tentativa (2.9); negada de vez → botão desabilitado e atalho para as
 *   configurações do app, reabilitado quando o [PermissionManager] reportar GRANTED.
 * - Aviso de privacidade: exibido na primeira abertura sem aceite (16.7) e de novo quando a
 *   resposta trouxer PRIVACY_CONSENT_REQUIRED (16.8).
 */
@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val sendMessage: SendMessageUseCase,
    observeConversation: ObserveConversationUseCase,
    observeAssistantMode: ObserveAssistantModeUseCase,
    observeLocalModelLoading: ObserveLocalModelLoadingUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val acceptPrivacyNotice: AcceptPrivacyNoticeUseCase,
    private val stt: SttEngine,
    private val tts: TtsEngine,
    private val wakeWord: WakeWordDetector,
    private val permissionManager: PermissionManager,
    private val confirmationGateway: ConfirmationGateway,
) : ViewModel() {

    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    // Entradas do voiceState.
    private var listening = false
    private var processing = false
    private var speaking = false
    private var modelLoading = false

    /** Captura em andamento (manual ou por palavra de ativação); fecha uma vez em [endCapture]. */
    private var captureActive = false
    private var finalHandled = false
    private var speechHeard = false
    private var noSpeechJob: Job? = null

    private var wakeWordEnabled = false
    private var backgroundListeningEnabled = false
    private var wakeWordRunning = false
    private var privacyChecked = false
    private var utteranceSeq = 0L

    private val ttsInitMutex = Mutex()

    /** Último resultado do init do TTS. Só `Ready` fica em cache; os demais são refeitos na próxima fala. */
    @Volatile private var ttsInitResult: TtsInitResult? = null

    /**
     * Inicializa o TTS, repetindo a tentativa enquanto não estiver pronto: assim uma voz pt-BR
     * instalada depois de abrir o app passa a valer na próxima resposta (4.3).
     */
    private suspend fun ensureTts(): TtsInitResult = ttsInitMutex.withLock {
        ttsInitResult?.takeIf { it is TtsInitResult.Ready }?.let { return it }
        val result = try {
            tts.initialize()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TtsInitResult.Failed(e.message ?: "falha ao inicializar o TTS")
        }
        ttsInitResult = result
        result
    }

    init {
        viewModelScope.launch { ensureTts() }
        viewModelScope.launch {
            observeConversation().collect { list ->
                _state.update { s ->
                    s.copy(messages = list.map { ChatMessageUi(it.id, it.role == Role.USER, it.text, it.mode) })
                }
            }
        }
        viewModelScope.launch {
            observeAssistantMode().collect { mode ->
                _state.update { it.copy(mode = mode) }
                refreshAvailability()
            }
        }
        viewModelScope.launch {
            observeLocalModelLoading().collect { loading ->
                modelLoading = loading
                refreshVoiceState()
            }
        }
        viewModelScope.launch { observeSettings().collect { onSettings(it.wakeWordEnabled, it.backgroundListeningEnabled, it.privacyConsentAccepted) } }
        viewModelScope.launch { stt.events.collect(::onSttEvent) }
        viewModelScope.launch {
            tts.state.collect { ttsState ->
                speaking = ttsState is TtsState.Speaking
                refreshVoiceState()
                if (ttsState is TtsState.Error && ttsInitResult is TtsInitResult.Ready) {
                    _state.update { it.copy(message = AssistantMessage.TTS_UNAVAILABLE) } // 4.9
                }
            }
        }
        viewModelScope.launch { wakeWord.detections.collect { onWakeWordDetected() } }
        viewModelScope.launch {
            confirmationGateway.pending.collect { pending -> _state.update { it.copy(pendingConfirmation = pending) } }
        }
        viewModelScope.launch {
            permissionManager.permissions
                .map { it[AppPermission.RECORD_AUDIO] }
                .distinctUntilChanged()
                .collect { status ->
                    if (status == PermissionStatus.GRANTED &&
                        _state.value.micDisabledReason == MicDisabledReason.PERMISSION
                    ) {
                        _state.update { it.copy(micEnabled = true, micDisabledReason = null) }
                        refreshAvailability()
                    }
                }
        }
        refreshAvailability()
    }

    // ---- Entradas da UI ----

    fun onInputChanged(text: String) {
        _state.update { it.copy(inputText = text.take(AssistantUiState.MAX_INPUT_LENGTH)) }
    }

    /** Envia o texto digitado, como o texto reconhecido por voz (2.7). */
    fun onSendClicked() {
        val text = _state.value.inputText
        if (text.isBlank() || processing) return
        _state.update { it.copy(inputText = "") }
        submit(text)
    }

    /** Toque no microfone: inicia a captura ou, se já ouvindo, encerra sem enviar parciais (2.1, 2.8). */
    fun onMicClicked() {
        if (listening) {
            stt.cancel()
            listening = false
            _state.update { it.copy(partialTranscript = null) }
            endCapture()
            return
        }
        if (!_state.value.micEnabled || processing) return
        viewModelScope.launch {
            when (permissionManager.request(AppPermission.RECORD_AUDIO)) {
                PermissionStatus.GRANTED -> startCapture(fromWakeWord = false)
                PermissionStatus.PERMANENTLY_DENIED -> _state.update {
                    it.copy(
                        message = AssistantMessage.MIC_REQUIRED,
                        micEnabled = false,
                        micDisabledReason = MicDisabledReason.PERMISSION,
                        shortcut = UiShortcut.APP_SETTINGS,
                        focusTextInput = true,
                    )
                }
                else -> _state.update { it.copy(message = AssistantMessage.MIC_REQUIRED, focusTextInput = true) }
            }
        }
    }

    /** Toque em qualquer ponto da tela durante a fala: interrompe o TTS (4.5). */
    fun onScreenTouched() {
        if (speaking) tts.stop()
    }

    fun onConfirmCall() = confirmationGateway.respond(ConfirmationOutcome.CONFIRMED)

    fun onDeclineCall() = confirmationGateway.respond(ConfirmationOutcome.DECLINED)

    fun onPrivacyAccepted() {
        _state.update { it.copy(showPrivacyNotice = false) }
        viewModelScope.launch {
            try {
                acceptPrivacyNotice()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = AssistantMessage.GENERIC_ERROR) }
            }
        }
    }

    /** Recusa: o aviso some e volta na próxima tentativa de usar a nuvem (16.8). */
    fun onPrivacyDeclined() {
        _state.update { it.copy(showPrivacyNotice = false) }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun onShortcutHandled() = _state.update { it.copy(shortcut = null) }

    fun onTextFocusHandled() = _state.update { it.copy(focusTextInput = false) }

    // ---- Orquestração ----

    private fun submit(text: String) {
        if (processing) return
        processing = true
        refreshVoiceState()
        viewModelScope.launch {
            try {
                val reply = sendMessage(text) ?: return@launch
                handleReply(reply)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = AssistantMessage.GENERIC_ERROR) }
            } finally {
                processing = false
                refreshVoiceState()
            }
        }
    }

    private suspend fun handleReply(reply: AssistantReply) {
        if (reply !is AssistantReply.Text) return // Empty: não falado (4.8)
        val effects = reply.notices.toEffects()
        _state.update {
            it.copy(
                message = effects.message ?: it.message,
                shortcut = effects.shortcut ?: it.shortcut,
                showPrivacyNotice = it.showPrivacyNotice || effects.showPrivacyNotice,
            )
        }
        if (reply.spokenText.isBlank()) return
        when (ensureTts()) {
            is TtsInitResult.Ready -> {
                if (!listening) tts.speak(reply.spokenText, "reply-${++utteranceSeq}") // 4.4
            }
            TtsInitResult.NoPtBrVoice -> _state.update { it.copy(shortcut = UiShortcut.INSTALL_TTS_DATA) } // 4.3
            is TtsInitResult.Failed -> _state.update { it.copy(message = AssistantMessage.TTS_UNAVAILABLE) } // 4.9
        }
    }

    private fun startCapture(fromWakeWord: Boolean) {
        if (listening || !_state.value.micEnabled) {
            if (fromWakeWord) resumeWakeWord()
            return
        }
        tts.stop() // barge-in antes de abrir o microfone (4.6)
        if (wakeWordRunning) (wakeWord as? WakeWordControl)?.pause()
        captureActive = true
        finalHandled = false
        speechHeard = false
        listening = true
        _state.update { it.copy(partialTranscript = null) }
        refreshVoiceState()
        stt.start(
            preferOffline = _state.value.mode == AssistantMode.OFFLINE_EDGE, // 2.6
            completeSilenceMillis = if (fromWakeWord) WAKE_NO_SPEECH_MILLIS else null,
        )
        if (fromWakeWord) {
            noSpeechJob = viewModelScope.launch {
                delay(WAKE_NO_SPEECH_MILLIS)
                if (captureActive && !speechHeard) { // 3.8: encerra sem executar comando
                    stt.cancel()
                    listening = false
                    _state.update { it.copy(partialTranscript = null) }
                    endCapture()
                }
            }
        }
    }

    private fun onSttEvent(event: SttEvent) {
        if (!captureActive) return
        when (event) {
            SttEvent.Ready -> Unit
            is SttEvent.Partial -> {
                if (event.text.isNotBlank()) speechHeard = true
                _state.update { it.copy(partialTranscript = event.text) }
            }
            is SttEvent.Final -> {
                listening = false
                _state.update { it.copy(partialTranscript = null) }
                val trimmed = event.text.trim()
                if (trimmed.isEmpty()) {
                    _state.update { it.copy(message = AssistantMessage.NOT_UNDERSTOOD) }
                } else if (!finalHandled) {
                    finalHandled = true
                    submit(trimmed)
                }
                endCapture()
            }
            is SttEvent.Error -> {
                listening = false
                _state.update { it.copy(partialTranscript = null) }
                when (event.type) {
                    SttErrorType.PERMISSION ->
                        _state.update { it.copy(message = AssistantMessage.MIC_REQUIRED, focusTextInput = true) }
                    SttErrorType.UNAVAILABLE -> _state.update {
                        it.copy(
                            message = AssistantMessage.STT_UNAVAILABLE,
                            micEnabled = false,
                            micDisabledReason = MicDisabledReason.UNAVAILABLE,
                            focusTextInput = true,
                        )
                    }
                    else -> _state.update { it.copy(message = AssistantMessage.NOT_UNDERSTOOD) }
                }
                endCapture()
            }
            SttEvent.End -> {
                listening = false
                _state.update { it.copy(partialTranscript = null) }
                endCapture()
            }
        }
    }

    private fun endCapture() {
        refreshVoiceState()
        if (!captureActive) return
        captureActive = false
        noSpeechJob?.cancel()
        noSpeechJob = null
        resumeWakeWord()
    }

    private fun onWakeWordDetected() {
        if (!wakeWordEnabled || processing) {
            resumeWakeWord()
            return
        }
        startCapture(fromWakeWord = true) // 2.10, 3.2
    }

    private fun resumeWakeWord() {
        if (wakeWordRunning) (wakeWord as? WakeWordControl)?.resume()
    }

    private fun onSettings(wakeEnabled: Boolean, backgroundEnabled: Boolean, privacyAccepted: Boolean) {
        backgroundListeningEnabled = backgroundEnabled
        if (wakeEnabled != wakeWordEnabled) {
            wakeWordEnabled = wakeEnabled
            if (wakeEnabled) {
                wakeWord.start()
                wakeWordRunning = true
            } else if (wakeWordRunning) {
                wakeWord.stop()
                wakeWordRunning = false
            }
        }
        if (privacyAccepted) {
            _state.update { it.copy(showPrivacyNotice = false) }
        } else if (!privacyChecked) {
            _state.update { it.copy(showPrivacyNotice = true) } // 16.7, primeira abertura
        }
        privacyChecked = true
    }

    /** Microfone indisponível sem reconhecimento ou em OFFLINE_EDGE sem pt-BR no dispositivo (2.5). */
    private fun refreshAvailability() {
        val current = _state.value
        if (current.micDisabledReason == MicDisabledReason.PERMISSION) return
        val available = stt.isRecognitionAvailable() &&
            (current.mode != AssistantMode.OFFLINE_EDGE || stt.isOnDeviceAvailable("pt-BR"))
        if (available) {
            if (current.micDisabledReason == MicDisabledReason.UNAVAILABLE) {
                _state.update { it.copy(micEnabled = true, micDisabledReason = null) }
            }
        } else if (current.micDisabledReason != MicDisabledReason.UNAVAILABLE) {
            _state.update {
                it.copy(
                    micEnabled = false,
                    micDisabledReason = MicDisabledReason.UNAVAILABLE,
                    message = AssistantMessage.STT_UNAVAILABLE,
                    focusTextInput = true,
                )
            }
        }
    }

    private fun refreshVoiceState() {
        val voiceState = when {
            listening -> VoiceState.LISTENING
            speaking -> VoiceState.SPEAKING
            modelLoading -> VoiceState.LOADING_MODEL // acima de PROCESSING (7.3)
            processing -> VoiceState.PROCESSING
            else -> VoiceState.IDLE
        }
        _state.update { it.copy(voiceState = voiceState) }
    }

    override fun onCleared() {
        if (captureActive) stt.cancel()
        tts.stop()
        // O serviço em primeiro plano reutiliza o detector quando a escuta em segundo plano está ligada (3.4).
        if (wakeWordRunning && !backgroundListeningEnabled) wakeWord.stop()
    }

    private companion object {
        /** Captura acionada pela palavra de ativação: 5 s sem fala encerram (3.8). */
        const val WAKE_NO_SPEECH_MILLIS = 5_000L
    }
}
