package br.com.ademar.kasko.presentation.settings.apikey

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.ademar.kasko.domain.logic.ApiKeyValidator
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyState
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.domain.usecase.ObserveApiKeyStateUseCase
import br.com.ademar.kasko.domain.usecase.RemoveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.RevealApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.SaveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.TestApiKeyResult
import br.com.ademar.kasko.domain.usecase.TestApiKeyUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tela de configuração da API Key (Requisito 11). Expõe só [state] somente leitura (17.5).
 *
 * Abrir o navegador fica na UI: [onCreateKeyLinkClicked] preenche [ApiKeyUiState.pendingLinkUrl]
 * e a UI informa o resultado por [onLinkOpened] ou [onLinkOpenFailed] (11.8).
 */
@HiltViewModel
class ApiKeyViewModel @Inject constructor(
    observeApiKeyState: ObserveApiKeyStateUseCase,
    private val saveApiKey: SaveApiKeyUseCase,
    private val testApiKey: TestApiKeyUseCase,
    private val removeApiKey: RemoveApiKeyUseCase,
    private val revealApiKey: RevealApiKeyUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(ApiKeyUiState())
    val state: StateFlow<ApiKeyUiState> = _state.asStateFlow()

    private var revealJob: Job? = null
    private var revealPressed = false
    private var saving = false

    init {
        viewModelScope.launch {
            observeApiKeyState().collect { keyState ->
                val masked = (keyState as? ApiKeyState.Present)?.masked
                _state.update { s ->
                    // A chave mudou (salva, removida ou corrompida): para de revelar a antiga.
                    val keyChanged = masked != s.savedMasked
                    s.copy(
                        savedMasked = masked,
                        revealing = if (keyChanged) false else s.revealing,
                        revealedKey = if (keyChanged) null else s.revealedKey,
                        message = if (keyState is ApiKeyState.Corrupted) ApiKeyMessage.KEY_CORRUPTED else s.message,
                    )
                }
                if (masked == null) cancelReveal()
            }
        }
    }

    /** 11.1: o campo não passa de [ApiKeyValidator.MAX_LENGTH]; excesso é recusado com aviso. */
    fun onInputChanged(value: String) {
        if (value.length > ApiKeyValidator.MAX_LENGTH) {
            _state.update { it.copy(validationError = ApiKeyValidationError.TOO_LONG) }
            return
        }
        _state.update { it.copy(input = value, validationError = null, testResult = null) }
    }

    /** 11.3, 11.5, 11.6, 11.9. O store apara e valida; a chave anterior é mantida em falha. */
    fun onSaveClicked() {
        val current = _state.value
        if (!current.controlsEnabled || saving) return
        saving = true
        viewModelScope.launch {
            val result = try {
                saveApiKey(current.input)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ApiKeySaveResult.StorageFailed
            } finally {
                saving = false
            }
            _state.update { s ->
                when (result) {
                    is ApiKeySaveResult.Saved -> s.copy(
                        input = "",
                        savedMasked = result.masked,
                        validationError = null,
                        testResult = null,
                        message = ApiKeyMessage.SAVED,
                    )
                    ApiKeySaveResult.Empty -> s.copy(validationError = ApiKeyValidationError.EMPTY)
                    ApiKeySaveResult.TooLong -> s.copy(validationError = ApiKeyValidationError.TOO_LONG)
                    ApiKeySaveResult.StorageFailed -> s.copy(message = ApiKeyMessage.STORAGE_FAILED)
                }
            }
        }
    }

    /** 11.4, 11.10: usa a chave digitada ou a salva; controles desabilitados até o resultado. */
    fun onTestConnectionClicked() {
        val current = _state.value
        if (!current.controlsEnabled) return
        _state.update { it.copy(testInProgress = true, testResult = null) }
        viewModelScope.launch {
            val result = try {
                testApiKey(current.input)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TestApiKeyResult.Tested(ConnectionTestResult.NO_NETWORK)
            }
            _state.update { s ->
                when (result) {
                    is TestApiKeyResult.Tested -> s.copy(testInProgress = false, testResult = result.result)
                    TestApiKeyResult.NoKey -> s.copy(testInProgress = false, message = ApiKeyMessage.NO_KEY_TO_TEST)
                    TestApiKeyResult.KeyCorrupted ->
                        s.copy(testInProgress = false, message = ApiKeyMessage.KEY_CORRUPTED)
                }
            }
        }
    }

    /** 11.7: só abre o diálogo; a remoção acontece em [onRemoveConfirmed]. */
    fun onRemoveClicked() {
        val current = _state.value
        if (!current.controlsEnabled || current.savedMasked == null) return
        _state.update { it.copy(showRemoveConfirmation = true) }
    }

    fun onRemoveConfirmed() {
        if (!_state.value.showRemoveConfirmation) return
        _state.update { it.copy(showRemoveConfirmation = false) }
        cancelReveal()
        viewModelScope.launch {
            removeApiKey()
            _state.update {
                it.copy(savedMasked = null, revealing = false, revealedKey = null, message = ApiKeyMessage.REMOVED)
            }
        }
    }

    /** Cancelar mantém a chave salva sem alteração (11.7). */
    fun onRemoveCancelled() {
        _state.update { it.copy(showRemoveConfirmation = false) }
    }

    /** 11.2: mostra a chave completa só enquanto o controle estiver pressionado. */
    fun onRevealPressed() {
        if (_state.value.savedMasked == null || revealPressed) return
        revealPressed = true
        revealJob = viewModelScope.launch {
            when (val read = revealApiKey()) {
                is ApiKeyReadResult.Present ->
                    if (revealPressed) _state.update { it.copy(revealing = true, revealedKey = read.key) }
                ApiKeyReadResult.None -> _state.update { it.copy(savedMasked = null) }
                ApiKeyReadResult.Corrupted ->
                    _state.update { it.copy(savedMasked = null, message = ApiKeyMessage.KEY_CORRUPTED) }
            }
        }
    }

    /** Soltar o controle volta a mascarar imediatamente (11.2). */
    fun onRevealReleased() = cancelReveal()

    /** Sair da tela também volta a mascarar (11.2). */
    fun onScreenHidden() = cancelReveal()

    /** 11.8: a UI abre [AI_STUDIO_API_KEY_URL] no navegador externo. */
    fun onCreateKeyLinkClicked() {
        _state.update { it.copy(pendingLinkUrl = AI_STUDIO_API_KEY_URL) }
    }

    fun onLinkOpened() {
        _state.update { it.copy(pendingLinkUrl = null) }
    }

    /** Nenhum app abriu o link (ex.: `ActivityNotFoundException`) (11.8). */
    fun onLinkOpenFailed() {
        _state.update { it.copy(pendingLinkUrl = null, message = ApiKeyMessage.LINK_OPEN_FAILED) }
    }

    fun onMessageShown() {
        _state.update { it.copy(message = null) }
    }

    override fun onCleared() {
        cancelReveal()
        super.onCleared()
    }

    private fun cancelReveal() {
        revealPressed = false
        revealJob?.cancel()
        revealJob = null
        if (_state.value.revealing || _state.value.revealedKey != null) {
            _state.update { it.copy(revealing = false, revealedKey = null) }
        }
    }

    companion object {
        const val AI_STUDIO_API_KEY_URL = "https://aistudio.google.com/app/apikey"
    }
}
