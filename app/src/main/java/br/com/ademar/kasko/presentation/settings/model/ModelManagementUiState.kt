package br.com.ademar.kasko.presentation.settings.model

import androidx.annotation.StringRes
import br.com.ademar.kasko.R

/** Item da lista de modelos (12.9): tamanho já formatado e data em dd/MM/aaaa. */
data class LocalModelUi(
    val id: String,
    val fileName: String,
    val sizeLabel: String,
    val importedAtLabel: String,
    val isActive: Boolean,
)

/** Etapa da importação. Fora de [Idle], "importar modelo" fica desabilitado (12.15). */
sealed interface ImportState {
    data object Idle : ImportState

    /** Verificações prévias em andamento (12.3–12.5). */
    data object Checking : ImportState

    /** Arquivo acima de 1,2 GB aguardando confirmação do alerta (15.3). [sizeLabel] `null` se desconhecido. */
    data class AwaitingSizeConfirmation(val fileName: String, val sizeLabel: String?) : ImportState

    /** Cópia em andamento, `percent` em 0..100; a UI mostra "cancelar" (12.2, 12.8). */
    data class Copying(val percent: Int) : ImportState

    /** Carga de teste do modelo (12.6). */
    data object Validating : ImportState
}

/** Mensagens únicas da tela; a UI exibe e chama [ModelManagementViewModel.onMessageShown]. */
enum class ModelMessage(@param:StringRes val textRes: Int) {
    INVALID_EXTENSION(R.string.model_import_invalid_extension),
    TOO_LARGE(R.string.model_import_too_large),

    /** Formato com `%1$s` = espaço necessário ([ModelManagementMessage.formatArg]). */
    INSUFFICIENT_SPACE(R.string.model_import_insufficient_space),
    IMPORT_DONE(R.string.model_import_done),
    IMPORT_CANCELLED(R.string.model_import_cancelled),
    COPY_FAILED(R.string.model_import_copy_failed),
    INCOMPATIBLE(R.string.model_import_incompatible),
    CORRUPTED(R.string.model_import_corrupted),
    VALIDATION_TIMEOUT(R.string.model_import_validation_timeout),
    DELETED(R.string.model_deleted),
    OPERATION_FAILED(R.string.model_operation_failed),
    FORCED_OFFLINE_NO_MODEL(R.string.model_forced_offline_no_model),
    FORCED_OFFLINE_LOAD_FAILED(R.string.model_forced_offline_load_failed),
}

/** Mensagem com argumento de formatação opcional (ex.: "1,23 GB" em [ModelMessage.INSUFFICIENT_SPACE]). */
data class ModelManagementMessage(val type: ModelMessage, val formatArg: String? = null)

/**
 * Estado da tela de gerenciamento de modelos (design, "ViewModels e estados de UI").
 *
 * - [models] vazio → a UI mostra [R.string.model_list_empty] e [totalSizeLabel] "0 MB" (12.16).
 * - [pendingDelete] = id do modelo cujo diálogo de exclusão está aberto (12.11).
 */
data class ModelManagementUiState(
    val models: List<LocalModelUi> = emptyList(),
    val totalSizeLabel: String = "0 MB",
    val import: ImportState = ImportState.Idle,
    val forcedOffline: Boolean = false,
    val message: ModelManagementMessage? = null,
    val pendingDelete: String? = null,
) {
    /** No máximo uma importação por vez (12.15). */
    val importEnabled: Boolean get() = import is ImportState.Idle

    /** "cancelar" visível durante cópia e validação (12.2, 12.8). */
    val cancelVisible: Boolean get() = import is ImportState.Copying || import is ImportState.Validating

    val isEmpty: Boolean get() = models.isEmpty()
}
