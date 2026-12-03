package br.com.ademar.kasko.presentation.settings.voice

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.permission.AppPermission
import br.com.ademar.kasko.presentation.components.MinTouchTarget
import br.com.ademar.kasko.presentation.components.SettingsTopAppBar
import br.com.ademar.kasko.presentation.permissions.appSettingsIntent
import br.com.ademar.kasko.presentation.permissions.permanentlyDeniedMessageRes
import br.com.ademar.kasko.presentation.theme.KaskoTheme

/**
 * Tela de configurações de voz (3.5, 3.7). A explicação prévia de permissão (14.2) é mostrada no
 * nível do app a partir do `AndroidPermissionManager`; aqui fica só o atalho para as
 * configurações do sistema quando a permissão foi negada de vez (14.4).
 */
@Composable
fun VoiceSettingsScreen(
    onBack: () -> Unit,
    viewModel: VoiceSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    VoiceSettingsContent(
        state = state,
        onBack = onBack,
        onWakeWordToggled = viewModel::onWakeWordToggled,
        onBackgroundListeningToggled = viewModel::onBackgroundListeningToggled,
        onOpenAppSettings = {
            try {
                context.startActivity(appSettingsIntent(context.packageName))
            } catch (_: ActivityNotFoundException) {
                // Sem tela de detalhes do app no sistema: só fecha o aviso.
            }
            viewModel.onPermanentlyDeniedShown()
        },
        onPermanentlyDeniedDismissed = viewModel::onPermanentlyDeniedShown,
        onMessageShown = viewModel::onMessageShown,
    )
}

/** Conteúdo sem estado da tela de voz; todo evento sobe por callback. */
@Composable
fun VoiceSettingsContent(
    state: VoiceSettingsUiState,
    onBack: () -> Unit,
    onWakeWordToggled: (Boolean) -> Unit,
    onBackgroundListeningToggled: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    onPermanentlyDeniedDismissed: () -> Unit,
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
        topBar = { SettingsTopAppBar(title = stringResource(R.string.voice_settings_title), onBack = onBack) },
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
            SettingSwitchRow(
                label = stringResource(R.string.voice_wake_word_label),
                description = stringResource(R.string.voice_wake_word_description),
                checked = state.wakeWordEnabled,
                enabled = !state.busy,
                onToggled = onWakeWordToggled,
            )
            SettingSwitchRow(
                label = stringResource(R.string.voice_background_label),
                description = stringResource(R.string.voice_background_description),
                checked = state.backgroundListeningEnabled,
                enabled = !state.busy,
                onToggled = onBackgroundListeningToggled,
            )
            if (state.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }

    state.permanentlyDeniedPermission?.let { permission ->
        AlertDialog(
            onDismissRequest = onPermanentlyDeniedDismissed,
            text = { Text(stringResource(permanentlyDeniedMessageRes(permission))) },
            confirmButton = {
                TextButton(onClick = onOpenAppSettings, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.permission_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = onPermanentlyDeniedDismissed, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.permission_action_not_now))
                }
            },
        )
    }
}

/** Linha inteira alternável (alvo de toque grande, 13.8), com rótulo e descrição. */
@Composable
private fun SettingSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onToggled: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onToggled),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Preview
@Composable
private fun VoiceSettingsContentPreview() {
    KaskoTheme {
        VoiceSettingsContent(
            state = VoiceSettingsUiState(
                wakeWordEnabled = true,
                permanentlyDeniedPermission = AppPermission.POST_NOTIFICATIONS,
            ),
            onBack = {},
            onWakeWordToggled = {},
            onBackgroundListeningToggled = {},
            onOpenAppSettings = {},
            onPermanentlyDeniedDismissed = {},
            onMessageShown = {},
        )
    }
}
