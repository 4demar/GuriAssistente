package br.com.ademar.kasko.presentation.settings.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.model.manager.StorageInfo
import br.com.ademar.kasko.domain.logic.SizeFormatter
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.Clock
import br.com.ademar.kasko.domain.repository.ImportFailureReason
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.domain.usecase.DeleteModelUseCase
import br.com.ademar.kasko.domain.usecase.ImportModelUseCase
import br.com.ademar.kasko.domain.usecase.ObserveModelsUseCase
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SetActiveModelUseCase
import br.com.ademar.kasko.domain.usecase.SetForcedOfflineUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tela de gerenciamento do modelo local (Requisito 12, 15.3). Expõe só [state] somente leitura (17.5).
 *
 * Abrir o seletor (`ACTION_OPEN_DOCUMENT`) fica na UI, que só deve fazê-lo com
 * [ModelManagementUiState.importEnabled]; o resultado chega por [onFileSelected] (`null` = seletor
 * fechado sem arquivo, nada muda, 12.1).
 *
 * [StorageInfo] (camada de dados do app) é injetado direto para ler o espaço livre antes das
 * verificações (12.5); não há equivalente no `:domain` porque só esta tela precisa dele.
 */
@HiltViewModel
class ModelManagementViewModel @Inject constructor(
    observeModels: ObserveModelsUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val importModel: ImportModelUseCase,
    private val setActiveModel: SetActiveModelUseCase,
    private val deleteModel: DeleteModelUseCase,
    private val setForcedOffline: SetForcedOfflineUseCase,
    private val storage: StorageInfo,
    private val clock: Clock,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(ModelManagementUiState())
    val state: StateFlow<ModelManagementUiState> = _state.asStateFlow()

    private var importJob: Job? = null
    private var pendingFile: SelectedFile? = null
    private var savedForcedOffline = false

    init {
        viewModelScope.launch {
            observeModels().collect { models ->
                val items = models.map { it.toUi() }
                val total = SizeFormatter.format(models.sumOf { it.sizeBytes.coerceAtLeast(0) })
                _state.update { s ->
                    s.copy(
                        models = items,
                        totalSizeLabel = total,
                        pendingDelete = s.pendingDelete?.takeIf { id -> models.any { it.id == id } },
                    )
                }
            }
        }
        viewModelScope.launch {
            observeSettings().collect { settings ->
                savedForcedOffline = settings.forcedOffline
                _state.update { it.copy(forcedOffline = settings.forcedOffline) }
            }
        }
    }

    /** Arquivo escolhido no seletor (12.1–12.5, 15.3). Ignorado se já houver importação (12.15). */
    fun onFileSelected(file: SelectedFile?) {
        if (file == null || !_state.value.importEnabled) return
        _state.update { it.copy(import = ImportState.Checking) }
        viewModelScope.launch {
            val precheck = try {
                val free = withContext(dispatchers.io) { storage.freeBytes() }
                importModel.precheck(file, free)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finishImport(ModelManagementMessage(ModelMessage.OPERATION_FAILED))
                return@launch
            }
            when (precheck) {
                ImportPrecheck.Accept -> startImport(file)
                ImportPrecheck.RequiresSizeConfirmation -> {
                    pendingFile = file
                    val sizeLabel = file.sizeBytes.takeIf { it >= 0 }?.let(SizeFormatter::format)
                    _state.update { it.copy(import = ImportState.AwaitingSizeConfirmation(file.fileName, sizeLabel)) }
                }
                ImportPrecheck.InvalidExtension -> finishImport(ModelManagementMessage(ModelMessage.INVALID_EXTENSION))
                ImportPrecheck.TooLarge -> finishImport(ModelManagementMessage(ModelMessage.TOO_LARGE))
                is ImportPrecheck.InsufficientSpace -> finishImport(
                    ModelManagementMessage(ModelMessage.INSUFFICIENT_SPACE, SizeFormatter.format(precheck.requiredBytes)),
                )
            }
        }
    }

    /** O usuário confirmou o alerta de tamanho acima de 1,2 GB (15.3). */
    fun onSizeWarningConfirmed() {
        val file = pendingFile ?: return
        if (_state.value.import !is ImportState.AwaitingSizeConfirmation) return
        pendingFile = null
        startImport(file)
    }

    /** Recusar o alerta não importa nada (15.3). */
    fun onSizeWarningDismissed() {
        if (_state.value.import !is ImportState.AwaitingSizeConfirmation) return
        pendingFile = null
        _state.update { it.copy(import = ImportState.Idle) }
    }

    /**
     * 12.8: cancela a coleta; o [br.com.ademar.kasko.domain.repository.ModelManager] interrompe a cópia e
     * apaga o arquivo parcial. Ele não emite `Cancelled` quando o coletor é cancelado, então a
     * mensagem é definida aqui.
     */
    fun onCancelImportClicked() {
        if (!_state.value.cancelVisible) return
        importJob?.cancel()
        importJob = null
        finishImport(ModelManagementMessage(ModelMessage.IMPORT_CANCELLED))
    }

    /** 12.10: o ModelManager persiste a escolha e descarrega o modelo anterior. */
    fun onActivateClicked(id: String) {
        val model = _state.value.models.firstOrNull { it.id == id } ?: return
        if (model.isActive) return
        viewModelScope.launch {
            runReportingFailure { setActiveModel(id) }
        }
    }

    /** 12.11: só abre o diálogo; a exclusão acontece em [onDeleteConfirmed]. */
    fun onDeleteClicked(id: String) {
        if (_state.value.models.none { it.id == id }) return
        _state.update { it.copy(pendingDelete = id) }
    }

    fun onDeleteConfirmed() {
        val id = _state.value.pendingDelete ?: return
        _state.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            if (runReportingFailure { deleteModel(id) }) {
                _state.update { it.copy(message = ModelManagementMessage(ModelMessage.DELETED)) }
            }
        }
    }

    /** Recusar mantém o arquivo e a lista (12.11). */
    fun onDeleteCancelled() {
        _state.update { it.copy(pendingDelete = null) }
    }

    /**
     * 12.13, 6.12: o interruptor muda na hora; ao ligar, a carga do modelo pode levar até 30 s e roda
     * em corrotina própria. Sem modelo ativo ou com falha de carga, o modo continua ligado e a tela avisa.
     */
    fun onForcedOfflineToggled(enabled: Boolean) {
        _state.update { it.copy(forcedOffline = enabled) }
        viewModelScope.launch {
            val result = try {
                setForcedOffline(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update {
                    it.copy(forcedOffline = savedForcedOffline, message = ModelManagementMessage(ModelMessage.OPERATION_FAILED))
                }
                return@launch
            }
            // Só avisa se o usuário não desligou o modo enquanto o modelo carregava.
            if (!enabled || !_state.value.forcedOffline) return@launch
            val message = when (result) {
                is LocalResult.Err -> if (result.error == LocalError.NoActiveModel) {
                    ModelMessage.FORCED_OFFLINE_NO_MODEL
                } else {
                    ModelMessage.FORCED_OFFLINE_LOAD_FAILED
                }
                else -> null
            }
            if (message != null) _state.update { it.copy(message = ModelManagementMessage(message)) }
        }
    }

    fun onMessageShown() {
        _state.update { it.copy(message = null) }
    }

    private fun startImport(file: SelectedFile) {
        _state.update { it.copy(import = ImportState.Copying(0)) }
        importJob = viewModelScope.launch {
            try {
                importModel(file).collect { progress ->
                    when (progress) {
                        is ImportProgress.Copying ->
                            _state.update { it.copy(import = ImportState.Copying(progress.percent.coerceIn(0, 100))) }
                        ImportProgress.Validating -> _state.update { it.copy(import = ImportState.Validating) }
                        is ImportProgress.Done -> finishImport(ModelManagementMessage(ModelMessage.IMPORT_DONE))
                        is ImportProgress.Failed -> finishImport(ModelManagementMessage(progress.reason.toMessage()))
                        ImportProgress.Cancelled -> finishImport(ModelManagementMessage(ModelMessage.IMPORT_CANCELLED))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finishImport(ModelManagementMessage(ModelMessage.COPY_FAILED))
            } finally {
                if (importJob === coroutineContext[Job]) importJob = null
            }
        }
    }

    private fun finishImport(message: ModelManagementMessage) {
        _state.update { it.copy(import = ImportState.Idle, message = message) }
    }

    /** Executa [block]; em erro, mostra [ModelMessage.OPERATION_FAILED] e devolve `false`. */
    private suspend fun runReportingFailure(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        _state.update { it.copy(message = ModelManagementMessage(ModelMessage.OPERATION_FAILED)) }
        false
    }

    private fun LocalModelInfo.toUi() = LocalModelUi(
        id = id,
        fileName = fileName,
        sizeLabel = SizeFormatter.format(sizeBytes.coerceAtLeast(0)),
        importedAtLabel = DATE_FORMAT.withZone(clock.zone()).format(Instant.ofEpochMilli(importedAtMillis)),
        isActive = isActive,
    )

    private fun ImportFailureReason.toMessage(): ModelMessage = when (this) {
        ImportFailureReason.COPY_FAILED -> ModelMessage.COPY_FAILED
        ImportFailureReason.INCOMPATIBLE -> ModelMessage.INCOMPATIBLE
        ImportFailureReason.CORRUPTED -> ModelMessage.CORRUPTED
        ImportFailureReason.VALIDATION_TIMEOUT -> ModelMessage.VALIDATION_TIMEOUT
    }

    private companion object {
        val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
