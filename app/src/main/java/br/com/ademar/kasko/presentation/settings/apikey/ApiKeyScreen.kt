package br.com.ademar.kasko.presentation.settings.apikey

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.logic.ApiKeyValidator
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.presentation.components.MinTouchTarget
import br.com.ademar.kasko.presentation.components.SettingsTopAppBar
import br.com.ademar.kasko.presentation.theme.KaskoTheme

/**
 * Tela da API Key (Requisito 11). Liga o [ApiKeyViewModel] ao [ApiKeyContent] e cuida dos efeitos
 * de plataforma: abrir o link do AI Studio (11.8) e voltar a mascarar ao sair da tela (11.2).
 */
@Composable
fun ApiKeyScreen(
    onBack: () -> Unit,
    viewModel: ApiKeyViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 11.8: abre o navegador externo; sem app capaz, avisa pela mensagem do ViewModel.
    val pendingUrl = state.pendingLinkUrl
    LaunchedEffect(pendingUrl) {
        if (pendingUrl == null) return@LaunchedEffect
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pendingUrl)))
            viewModel.onLinkOpened()
        } catch (_: ActivityNotFoundException) {
            viewModel.onLinkOpenFailed()
        }
    }

    // 11.2: sair da tela ou mandar o app para segundo plano volta a mascarar a chave.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenHidden() }
    DisposableEffect(viewModel) {
        onDispose { viewModel.onScreenHidden() }
    }

    ApiKeyContent(
        state = state,
        onBack = onBack,
        onInputChanged = viewModel::onInputChanged,
        onSaveClicked = viewModel::onSaveClicked,
        onTestConnectionClicked = viewModel::onTestConnectionClicked,
        onRemoveClicked = viewModel::onRemoveClicked,
        onRemoveConfirmed = viewModel::onRemoveConfirmed,
        onRemoveCancelled = viewModel::onRemoveCancelled,
        onRevealPressed = viewModel::onRevealPressed,
        onRevealReleased = viewModel::onRevealReleased,
        onCreateKeyLinkClicked = viewModel::onCreateKeyLinkClicked,
        onMessageShown = viewModel::onMessageShown,
    )
}

/** Conteúdo sem estado da tela da API Key; todo evento sobe por callback. */
@Composable
fun ApiKeyContent(
    state: ApiKeyUiState,
    onBack: () -> Unit,
    onInputChanged: (String) -> Unit,
    onSaveClicked: () -> Unit,
    onTestConnectionClicked: () -> Unit,
    onRemoveClicked: () -> Unit,
    onRemoveConfirmed: () -> Unit,
    onRemoveCancelled: () -> Unit,
    onRevealPressed: () -> Unit,
    onRevealReleased: () -> Unit,
    onCreateKeyLinkClicked: () -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val messageText = state.message?.let { stringResource(it.textRes) }
    LaunchedEffect(state.message) {
        if (messageText != null) {
            snackbarHostState.showSnackbar(messageText)
            onMessageShown()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { SettingsTopAppBar(title = stringResource(R.string.api_key_screen_title), onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SavedKeyCard(
                displayedKey = state.displayedKey,
                hasSavedKey = state.savedMasked != null,
                onRevealPressed = onRevealPressed,
                onRevealReleased = onRevealReleased,
            )

            ApiKeyField(state = state, onInputChanged = onInputChanged)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onSaveClicked,
                    enabled = state.controlsEnabled,
                    modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                ) {
                    Text(stringResource(R.string.api_key_save))
                }
                OutlinedButton(
                    onClick = onTestConnectionClicked,
                    enabled = state.controlsEnabled,
                    modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                ) {
                    Text(stringResource(R.string.api_key_test))
                }
            }

            TestStatus(state)

            OutlinedButton(
                onClick = onRemoveClicked,
                enabled = state.controlsEnabled && state.savedMasked != null,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
            ) {
                Text(stringResource(R.string.api_key_remove))
            }

            TextButton(
                onClick = onCreateKeyLinkClicked,
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Text(stringResource(R.string.api_key_create_link))
            }
        }
    }

    if (state.showRemoveConfirmation) {
        AlertDialog(
            onDismissRequest = onRemoveCancelled,
            title = { Text(stringResource(R.string.api_key_remove_title)) },
            text = { Text(stringResource(R.string.api_key_remove_message)) },
            confirmButton = {
                TextButton(onClick = onRemoveConfirmed, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.api_key_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onRemoveCancelled, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.screen_cancel))
                }
            },
        )
    }
}

@Composable
private fun SavedKeyCard(
    displayedKey: String?,
    hasSavedKey: Boolean,
    onRevealPressed: () -> Unit,
    onRevealReleased: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.api_key_saved_label), style = MaterialTheme.typography.labelLarge)
            Text(
                text = displayedKey ?: stringResource(R.string.api_key_none),
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = if (displayedKey != null) FontFamily.Monospace else null,
            )
            if (hasSavedKey) {
                RevealWhilePressedButton(onPressed = onRevealPressed, onReleased = onRevealReleased)
            }
        }
    }
}

/**
 * Controle "segure para ver" (11.2): revela só enquanto o dedo está apoiado. Um `Button` comum
 * não serve porque consome o toque sem expor o momento em que é solto.
 */
@Composable
private fun RevealWhilePressedButton(onPressed: () -> Unit, onReleased: () -> Unit) {
    val currentOnPressed by rememberUpdatedState(onPressed)
    val currentOnReleased by rememberUpdatedState(onReleased)
    val description = stringResource(R.string.api_key_reveal_description)
    val shape = RoundedCornerShape(50)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = MinTouchTarget)
            .widthIn(min = MinTouchTarget)
            .clip(shape)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        currentOnPressed()
                        try {
                            tryAwaitRelease()
                        } finally {
                            currentOnReleased()
                        }
                    },
                )
            }
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(R.string.api_key_reveal),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ApiKeyField(state: ApiKeyUiState, onInputChanged: (String) -> Unit) {
    val error = state.validationError
    OutlinedTextField(
        value = state.input,
        onValueChange = onInputChanged,
        label = { Text(stringResource(R.string.api_key_field_label)) },
        singleLine = true,
        isError = error != null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        supportingText = {
            Text(
                text = if (error != null) {
                    stringResource(error.messageRes)
                } else {
                    stringResource(R.string.api_key_field_counter, state.input.length, ApiKeyValidator.MAX_LENGTH)
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TestStatus(state: ApiKeyUiState) {
    when {
        state.testInProgress -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.api_key_testing), style = MaterialTheme.typography.bodyMedium)
        }
        else -> state.testResult?.let { result ->
            Text(
                text = stringResource(result.messageRes()),
                style = MaterialTheme.typography.bodyMedium,
                color = if (result == ConnectionTestResult.SUCCESS) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
    }
}

@Preview
@Composable
private fun ApiKeyContentPreview() {
    KaskoTheme {
        ApiKeyContent(
            state = ApiKeyUiState(savedMasked = "AIza••••••••1234", testInProgress = true),
            onBack = {},
            onInputChanged = {},
            onSaveClicked = {},
            onTestConnectionClicked = {},
            onRemoveClicked = {},
            onRemoveConfirmed = {},
            onRemoveCancelled = {},
            onRevealPressed = {},
            onRevealReleased = {},
            onCreateKeyLinkClicked = {},
            onMessageShown = {},
        )
    }
}
