package br.com.ademar.kasko.presentation.settings.model

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.presentation.components.MinTouchTarget
import br.com.ademar.kasko.presentation.components.SettingsTopAppBar
import br.com.ademar.kasko.presentation.theme.KaskoTheme

/**
 * Tela de gerenciamento do modelo local (Requisito 12, 15.3). Abre o seletor do SAF
 * (`ACTION_OPEN_DOCUMENT`) e converte o Uri escolhido em [SelectedFile]; a cópia começa logo em
 * seguida, então não é preciso guardar permissão persistente do Uri.
 */
@Composable
fun ModelManagementScreen(
    onBack: () -> Unit,
    viewModel: ModelManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val contentResolver = LocalContext.current.contentResolver

    // 12.1: seletor fechado sem arquivo devolve null e nada muda.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.onFileSelected(uri?.let { contentResolver.toSelectedFile(it) })
    }

    ModelManagementContent(
        state = state,
        onBack = onBack,
        onImportClicked = { if (state.importEnabled) picker.launch(arrayOf("*/*")) },
        onSizeWarningConfirmed = viewModel::onSizeWarningConfirmed,
        onSizeWarningDismissed = viewModel::onSizeWarningDismissed,
        onCancelImportClicked = viewModel::onCancelImportClicked,
        onActivateClicked = viewModel::onActivateClicked,
        onDeleteClicked = viewModel::onDeleteClicked,
        onDeleteConfirmed = viewModel::onDeleteConfirmed,
        onDeleteCancelled = viewModel::onDeleteCancelled,
        onForcedOfflineToggled = viewModel::onForcedOfflineToggled,
        onMessageShown = viewModel::onMessageShown,
    )
}

/**
 * Lê nome e tamanho do documento. Sem nome, usa o último segmento do Uri; sem tamanho, -1
 * (o ViewModel trata tamanho desconhecido).
 */
private fun ContentResolver.toSelectedFile(uri: Uri): SelectedFile {
    var name: String? = null
    var size = -1L
    try {
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    } catch (_: Exception) {
        // Provedor sem suporte à consulta: segue com os valores padrão.
    }
    val fileName = name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty()
    return SelectedFile(uri = uri.toString(), fileName = fileName, sizeBytes = size)
}

/** Conteúdo sem estado da tela de modelos; todo evento sobe por callback. */
@Composable
fun ModelManagementContent(
    state: ModelManagementUiState,
    onBack: () -> Unit,
    onImportClicked: () -> Unit,
    onSizeWarningConfirmed: () -> Unit,
    onSizeWarningDismissed: () -> Unit,
    onCancelImportClicked: () -> Unit,
    onActivateClicked: (String) -> Unit,
    onDeleteClicked: (String) -> Unit,
    onDeleteConfirmed: () -> Unit,
    onDeleteCancelled: () -> Unit,
    onForcedOfflineToggled: (Boolean) -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val message = state.message
    val messageText = message?.let { m ->
        m.formatArg?.let { arg -> stringResource(m.type.textRes, arg) } ?: stringResource(m.type.textRes)
    }
    LaunchedEffect(message) {
        if (messageText != null) {
            snackbarHostState.showSnackbar(messageText)
            onMessageShown()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { SettingsTopAppBar(title = stringResource(R.string.model_screen_title), onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "forced_offline") {
                ForcedOfflineRow(checked = state.forcedOffline, onToggled = onForcedOfflineToggled)
            }
            item(key = "import") {
                ImportSection(state = state, onImportClicked = onImportClicked, onCancelImportClicked = onCancelImportClicked)
            }
            item(key = "total") {
                Text(
                    text = stringResource(R.string.model_total_size, state.totalSizeLabel),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (state.isEmpty) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.model_list_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            } else {
                items(state.models, key = { it.id }) { model ->
                    ModelItem(model = model, onActivateClicked = onActivateClicked, onDeleteClicked = onDeleteClicked)
                }
            }
        }
    }

    (state.import as? ImportState.AwaitingSizeConfirmation)?.let { awaiting ->
        SizeWarningDialog(awaiting, onConfirm = onSizeWarningConfirmed, onDismiss = onSizeWarningDismissed)
    }

    state.pendingDelete?.let { id ->
        val fileName = state.models.firstOrNull { it.id == id }?.fileName.orEmpty()
        AlertDialog(
            onDismissRequest = onDeleteCancelled,
            title = { Text(stringResource(R.string.model_delete_title)) },
            text = { Text(stringResource(R.string.model_delete_confirmation, fileName)) },
            confirmButton = {
                TextButton(onClick = onDeleteConfirmed, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.model_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onDeleteCancelled, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.screen_cancel))
                }
            },
        )
    }
}

@Composable
private fun ForcedOfflineRow(checked: Boolean, onToggled: (Boolean) -> Unit) {
    // A linha inteira alterna o interruptor (alvo de toque grande, 13.8).
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onToggled),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.model_forced_offline_label), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.model_forced_offline_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ImportSection(
    state: ModelManagementUiState,
    onImportClicked: () -> Unit,
    onCancelImportClicked: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onImportClicked,
            enabled = state.importEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
        ) {
            Text(stringResource(R.string.model_import))
        }
        when (val importState = state.import) {
            ImportState.Checking -> IndeterminateProgress(stringResource(R.string.model_import_checking))
            ImportState.Validating -> IndeterminateProgress(stringResource(R.string.model_import_validating))
            is ImportState.Copying -> {
                Text(
                    stringResource(R.string.model_import_copying, importState.percent),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(
                    progress = { importState.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ImportState.Idle, is ImportState.AwaitingSizeConfirmation -> Unit
        }
        if (state.cancelVisible) {
            OutlinedButton(
                onClick = onCancelImportClicked,
                modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
            ) {
                Text(stringResource(R.string.model_import_cancel))
            }
        }
    }
}

@Composable
private fun IndeterminateProgress(label: String) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ModelItem(
    model: LocalModelUi,
    onActivateClicked: (String) -> Unit,
    onDeleteClicked: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = model.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (model.isActive) {
                    Spacer(Modifier.width(8.dp))
                    ActiveBadge()
                }
            }
            Text(stringResource(R.string.model_item_size, model.sizeLabel), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.model_item_date, model.importedAtLabel), style = MaterialTheme.typography.bodyMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                if (!model.isActive) {
                    OutlinedButton(
                        onClick = { onActivateClicked(model.id) },
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                    ) {
                        Text(stringResource(R.string.model_activate))
                    }
                }
                TextButton(
                    onClick = { onDeleteClicked(model.id) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) {
                    Text(stringResource(R.string.model_delete))
                }
            }
        }
    }
}

@Composable
private fun ActiveBadge() {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = stringResource(R.string.model_active_badge),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SizeWarningDialog(
    awaiting: ImportState.AwaitingSizeConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fileLine = awaiting.sizeLabel?.let { stringResource(R.string.model_size_warning_file_with_size, awaiting.fileName, it) }
        ?: stringResource(R.string.model_size_warning_file, awaiting.fileName)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_size_warning_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.model_size_warning))
                Text(fileLine, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.model_size_warning_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.screen_cancel))
            }
        },
    )
}

@Preview
@Composable
private fun ModelManagementContentPreview() {
    KaskoTheme {
        ModelManagementContent(
            state = ModelManagementUiState(
                models = listOf(
                    LocalModelUi("1", "gemma-2b-it.task", "1,25 GB", "10/05/2025", isActive = true),
                    LocalModelUi("2", "phi-mini.bin", "900 MB", "02/06/2025", isActive = false),
                ),
                totalSizeLabel = "2,15 GB",
                import = ImportState.Copying(42),
            ),
            onBack = {},
            onImportClicked = {},
            onSizeWarningConfirmed = {},
            onSizeWarningDismissed = {},
            onCancelImportClicked = {},
            onActivateClicked = {},
            onDeleteClicked = {},
            onDeleteConfirmed = {},
            onDeleteCancelled = {},
            onForcedOfflineToggled = {},
            onMessageShown = {},
        )
    }
}
