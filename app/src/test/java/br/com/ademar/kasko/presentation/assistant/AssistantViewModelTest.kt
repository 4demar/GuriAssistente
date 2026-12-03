package br.com.ademar.kasko.presentation.assistant

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.ReplyNotice
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.model.VoiceState
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.domain.permission.PermissionManager
import br.com.ademar.kasko.domain.permission.PermissionStatus
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.testing.FakeConfirmationGateway
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.testing.InMemoryConversationMemory
import br.com.ademar.kasko.domain.usecase.AcceptPrivacyNoticeUseCase
import br.com.ademar.kasko.domain.usecase.ObserveAssistantModeUseCase
import br.com.ademar.kasko.domain.usecase.ObserveConversationUseCase
import br.com.ademar.kasko.domain.usecase.ObserveLocalModelLoadingUseCase
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SendMessageUseCase
import br.com.ademar.kasko.domain.voice.SttEngine
import br.com.ademar.kasko.domain.voice.SttEvent
import br.com.ademar.kasko.domain.voice.TtsEngine
import br.com.ademar.kasko.domain.voice.TtsInitResult
import br.com.ademar.kasko.domain.voice.TtsState
import br.com.ademar.kasko.domain.voice.VoiceInfo
import br.com.ademar.kasko.domain.voice.WakePhrase
import br.com.ademar.kasko.domain.voice.WakeWordControl
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val calls = mutableListOf<String>()
    private val repository = FakeRepository()
    private val settings = FakeSettingsRepository(SettingsSnapshot(privacyConsentAccepted = true))
    private val stt = FakeStt(calls)
    private val tts = FakeTts(calls)
    private val wakeWord = FakeWakeWord(calls)
    private val gateway = FakeConfirmationGateway(autoOutcome = null)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = AssistantViewModel(
        SendMessageUseCase(repository),
        ObserveConversationUseCase(InMemoryConversationMemory()),
        ObserveAssistantModeUseCase(repository),
        ObserveLocalModelLoadingUseCase(repository),
        ObserveSettingsUseCase(settings),
        AcceptPrivacyNoticeUseCase(settings),
        stt,
        tts,
        wakeWord,
        GrantingPermissionManager(),
        gateway,
    )

    @Test
    fun `final do STT envia o texto aparado uma vez e fala a resposta`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.onMicClicked()
        advanceUntilIdle()
        assertEquals(VoiceState.LISTENING, vm.state.value.voiceState)

        stt.emit(SttEvent.Partial("que horas"))
        advanceUntilIdle()
        assertEquals("que horas", vm.state.value.partialTranscript)

        stt.emit(SttEvent.Final("  que horas são  "))
        stt.emit(SttEvent.Final("que horas são"))
        stt.emit(SttEvent.End)
        advanceUntilIdle()

        assertEquals(listOf("que horas são"), repository.sent)
        assertNull(vm.state.value.partialTranscript)
        assertEquals(listOf("Agora são 10h."), tts.spoken)
        assertEquals(VoiceState.SPEAKING, vm.state.value.voiceState)
    }

    @Test
    fun `final em branco nao envia nada e mostra mensagem de nao entendi`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.onMicClicked()
        advanceUntilIdle()
        stt.emit(SttEvent.Final("   "))
        advanceUntilIdle()

        assertTrue(repository.sent.isEmpty())
        assertEquals(AssistantMessage.NOT_UNDERSTOOD, vm.state.value.message)
        assertEquals(VoiceState.IDLE, vm.state.value.voiceState)
        assertTrue(vm.state.value.micEnabled)
    }

    @Test
    fun `LOADING_MODEL tem prioridade sobre PROCESSING e resposta Empty nao e falada`() = runTest(dispatcher) {
        val gate = CompletableDeferred<AssistantReply>()
        repository.gate = gate
        val vm = viewModel()
        advanceUntilIdle()

        vm.onInputChanged("oi")
        vm.onSendClicked()
        advanceUntilIdle()
        assertEquals(VoiceState.PROCESSING, vm.state.value.voiceState)
        assertFalse(vm.state.value.sendEnabled)

        repository.loading.value = true
        advanceUntilIdle()
        assertEquals(VoiceState.LOADING_MODEL, vm.state.value.voiceState)

        repository.loading.value = false
        gate.complete(AssistantReply.Empty(AssistantMode.OFFLINE_EDGE))
        advanceUntilIdle()

        assertEquals(VoiceState.IDLE, vm.state.value.voiceState)
        assertTrue(tts.spoken.isEmpty())
    }

    @Test
    fun `microfone durante a fala para o TTS antes de iniciar o STT`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onInputChanged("conta uma piada")
        vm.onSendClicked()
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, vm.state.value.voiceState)
        calls.clear()

        vm.onMicClicked()
        advanceUntilIdle()

        assertEquals(listOf("tts.stop", "stt.start(false,null)"), calls)
        assertEquals(VoiceState.LISTENING, vm.state.value.voiceState)
    }

    @Test
    fun `palavra de ativacao abre captura de 5 s e retoma o detector sem fala`() = runTest(dispatcher) {
        settings.set(SettingsSnapshot(privacyConsentAccepted = true, wakeWordEnabled = true))
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue("wake.start" in calls)
        calls.clear()

        wakeWord.detections.emit(WakePhrase.EI_KASKO)
        runCurrent()
        assertEquals(listOf("tts.stop", "wake.pause", "stt.start(false,5000)"), calls)
        assertEquals(VoiceState.LISTENING, vm.state.value.voiceState)

        advanceUntilIdle() // 5 s virtuais sem fala (3.8)

        assertEquals(listOf("tts.stop", "wake.pause", "stt.start(false,5000)", "stt.cancel", "wake.resume"), calls)
        assertTrue(repository.sent.isEmpty())
        assertEquals(VoiceState.IDLE, vm.state.value.voiceState)
    }

    @Test
    fun `avisos viram mensagem e atalho e a confirmacao de ligacao e respondida`() = runTest(dispatcher) {
        repository.reply = AssistantReply.Text(
            "Usei o modelo local.",
            AssistantMode.OFFLINE_EDGE,
            setOf(ReplyNotice.API_KEY_INVALID_WARNING),
        )
        val vm = viewModel()
        advanceUntilIdle()
        vm.onInputChanged("oi")
        vm.onSendClicked()
        advanceUntilIdle()

        assertEquals(AssistantMessage.API_KEY_INVALID, vm.state.value.message)
        assertEquals(UiShortcut.API_KEY, vm.state.value.shortcut)

        var outcome: ConfirmationOutcome? = null
        launch { outcome = gateway.requestCallConfirmation(CallTarget("Mãe", "+5551999999999")) }
        runCurrent()
        assertEquals("Mãe", vm.state.value.pendingConfirmation?.target?.displayName)

        vm.onDeclineCall()
        advanceUntilIdle()
        assertEquals(ConfirmationOutcome.DECLINED, outcome)
        assertNull(vm.state.value.pendingConfirmation)
    }

    private class FakeRepository : HybridAssistantRepository {
        val sent = mutableListOf<String>()
        val loading = MutableStateFlow(false)
        var gate: CompletableDeferred<AssistantReply>? = null
        var reply: AssistantReply = AssistantReply.Text("Agora são 10h.", AssistantMode.ONLINE_CLOUD)

        override val assistantMode = MutableStateFlow(AssistantMode.ONLINE_CLOUD)
        override val localModelLoading = loading

        override suspend fun send(userText: String): AssistantReply {
            sent += userText
            return gate?.await() ?: reply
        }

        override suspend fun onForcedOfflineChanged(enabled: Boolean) = Unit
    }

    private class FakeStt(private val calls: MutableList<String>) : SttEngine {
        override val events = MutableSharedFlow<SttEvent>(extraBufferCapacity = 16)
        fun emit(event: SttEvent) = check(events.tryEmit(event))
        override fun isRecognitionAvailable() = true
        override fun isOnDeviceAvailable(locale: String) = true
        override fun start(preferOffline: Boolean, completeSilenceMillis: Long?) {
            calls += "stt.start($preferOffline,$completeSilenceMillis)"
        }
        override fun stop() {
            calls += "stt.stop"
        }
        override fun cancel() {
            calls += "stt.cancel"
        }
    }

    private class FakeTts(private val calls: MutableList<String>) : TtsEngine {
        private val voice = VoiceInfo("pt-br-x-ptd-local", "pt-BR")
        override val state = MutableStateFlow<TtsState>(TtsState.Initializing)
        val spoken = mutableListOf<String>()
        override suspend fun initialize(): TtsInitResult {
            state.value = TtsState.Ready(voice)
            return TtsInitResult.Ready(voice, isMale = true)
        }
        override fun speak(text: String, utteranceId: String) {
            spoken += text
            state.value = TtsState.Speaking(utteranceId)
        }
        override fun stop() {
            calls += "tts.stop"
            state.value = TtsState.Ready(voice)
        }
    }

    private class FakeWakeWord(private val calls: MutableList<String>) : WakeWordDetector, WakeWordControl {
        override val detections = MutableSharedFlow<WakePhrase>()
        override fun start() {
            calls += "wake.start"
        }
        override fun stop() {
            calls += "wake.stop"
        }
        override fun pause() {
            calls += "wake.pause"
        }
        override fun resume() {
            calls += "wake.resume"
        }
    }

    private class GrantingPermissionManager : PermissionManager {
        override val permissions: StateFlow<Map<AppPermission, PermissionStatus>> =
            MutableStateFlow(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED))
        override suspend fun request(permission: AppPermission) = PermissionStatus.GRANTED
        override fun refresh() = Unit
    }
}
