package br.com.ademar.kasko.presentation.assistant

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.VoiceState
import br.com.ademar.kasko.presentation.components.ConfirmationDialog
import br.com.ademar.kasko.presentation.components.MessageBubble
import br.com.ademar.kasko.presentation.components.MinTouchTarget
import br.com.ademar.kasko.presentation.components.StateIndicator
import br.com.ademar.kasko.presentation.permissions.appSettingsIntent
import br.com.ademar.kasko.presentation.privacy.PrivacyNoticeDialog
import br.com.ademar.kasko.presentation.theme.KaskoTheme
import kotlinx.coroutines.launch

/**
 * Tela principal do assistente (Requisito 13, 2.1, 2.3, 2.5, 2.7, 4.3, 4.5, 14.3, 14.4, 16.7, 16.8).
 *
 * Os atalhos do ViewModel ([UiShortcut]) aparecem numa faixa com "Abrir" e "Dispensar": a
 * navegação só acontece com o toque do usuário. Ambos os botões consomem o atalho
 * ([AssistantViewModel.onShortcutHandled]).
 */
@Composable
fun AssistantScreen(
    onOpenApiKey: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    viewModel: AssistantViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val openFailedText = stringResource(R.string.assistant_screen_shortcut_failed)

    AssistantContent(
        state = state,
        onInputChanged = viewModel::onInputChanged,
        onSendClicked = viewModel::onSendClicked,
        onMicClicked = viewModel::onMicClicked,
        onScreenTouched = viewModel::onScreenTouched,
        onOpenApiKey = onOpenApiKey,
        onOpenModels = onOpenModels,
        onOpenVoiceSettings = onOpenVoiceSettings,
        onShortcutOpen = { shortcut ->
            viewModel.onShortcutHandled()
            val opened = when (shortcut) {
                UiShortcut.API_KEY -> { onOpenApiKey(); true }
                UiShortcut.MODEL_MANAGEMENT -> { onOpenModels(); true }
                // 4.3: tela do sistema para instalar dados de voz.
                UiShortcut.INSTALL_TTS_DATA ->
                    context.tryStartActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                // 14.4: configurações do Kasko no sistema.
                UiShortcut.APP_SETTINGS -> context.tryStartActivity(appSettingsIntent(context.packageName))
            }
            if (!opened) scope.launch { snackbarHostState.showSnackbar(openFailedText) }
        },
        onShortcutDismissed = viewModel::onShortcutHandled,
        onConfirmCall = viewModel::onConfirmCall,
        onDeclineCall = viewModel::onDeclineCall,
        onPrivacyAccepted = viewModel::onPrivacyAccepted,
        onPrivacyDeclined = viewModel::onPrivacyDeclined,
        onMessageShown = viewModel::onMessageShown,
        onTextFocusHandled = viewModel::onTextFocusHandled,
        snackbarHostState = snackbarHostState,
    )
}

private fun Context.tryStartActivity(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Conteúdo sem estado da tela do assistente; todo evento sobe por callback. */
@Composable
fun AssistantContent(
    state: AssistantUiState,
    onInputChanged: (String) -> Unit,
    onSendClicked: () -> Unit,
    onMicClicked: () -> Unit,
    onScreenTouched: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onShortcutOpen: (UiShortcut) -> Unit,
    onShortcutDismissed: () -> Unit,
    onConfirmCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onPrivacyAccepted: () -> Unit,
    onPrivacyDeclined: () -> Unit,
    onMessageShown: () -> Unit,
    onTextFocusHandled: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    // Mensagem transitória: SnackbarDuration.Long (10 s) ≥ MIN_VISIBLE_MILLIS (2.4).
    val message = state.message
    val messageText = message?.let { stringResource(it.textRes) }
    LaunchedEffect(message) {
        if (messageText != null) {
            snackbarHostState.showSnackbar(messageText, duration = SnackbarDuration.Long)
            onMessageShown()
        }
    }

    // Foco no campo de texto quando a voz não está disponível (2.5, 2.9).
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(state.focusTextInput) {
        if (state.focusTextInput) {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // Campo ainda não anexado: segue sem foco.
            }
            onTextFocusHandled()
        }
    }

    // 13.6: rola até a mensagem mais recente sempre que uma nova chega.
    val listState = rememberLazyListState()
    val messageCount = state.messages.size
    LaunchedEffect(messageCount) {
        if (messageCount > 0) listState.animateScrollToItem(messageCount - 1)
    }

    // 4.5: qualquer toque na tela interrompe a fala. Observa o "down" no passe inicial sem
    // consumir, então rolagem, botões e campo de texto continuam funcionando.
    val currentOnScreenTouched by rememberUpdatedState(onScreenTouched)
    val touchModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            currentOnScreenTouched()
        }
    }

    Scaffold(
        modifier = modifier.then(touchModifier),
        topBar = {
            AssistantTopBar(
                onOpenApiKey = onOpenApiKey,
                onOpenModels = onOpenModels,
                onOpenVoiceSettings = onOpenVoiceSettings,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            InputBar(
                state = state,
                focusRequester = focusRequester,
                onInputChanged = onInputChanged,
                onSendClicked = onSendClicked,
                onMicClicked = onMicClicked,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StateIndicator(
                voiceState = state.voiceState,
                mode = state.mode,
                indicatorSize = 72.dp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (state.isConversationEmpty) {
                    EmptyConversation(Modifier.align(Alignment.Center))
                } else {
                    ConversationList(state.messages, listState)
                }
            }
            state.partialTranscript?.takeIf { it.isNotBlank() }?.let { PartialTranscript(it) }
            state.shortcut?.let { shortcut ->
                ShortcutBar(
                    shortcut = shortcut,
                    onOpen = { onShortcutOpen(shortcut) },
                    onDismiss = onShortcutDismissed,
                )
            }
        }
    }

    state.pendingConfirmation?.let { pending ->
        ConfirmationDialog(confirmation = pending, onConfirm = onConfirmCall, onCancel = onDeclineCall)
    }
    if (state.showPrivacyNotice) {
        PrivacyNoticeDialog(onAccept = onPrivacyAccepted, onDecline = onPrivacyDeclined)
    }
}

/** Barra superior com o menu das telas de configuração: 2 toques até cada uma (13.7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssistantTopBar(
    onOpenApiKey: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.assistant_screen_title)) },
        actions = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(MoreVertIcon, contentDescription = stringResource(R.string.assistant_screen_settings_menu))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.assistant_screen_menu_api_key)) },
                        onClick = { menuOpen = false; onOpenApiKey() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.assistant_screen_menu_models)) },
                        onClick = { menuOpen = false; onOpenModels() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.assistant_screen_menu_voice)) },
                        onClick = { menuOpen = false; onOpenVoiceSettings() },
                    )
                }
            }
        },
    )
}

@Composable
private fun EmptyConversation(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.assistant_screen_empty),
        modifier = modifier.padding(horizontal = 32.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** Mais antiga no topo, mais recente na base (13.5). */
@Composable
private fun ConversationList(messages: List<ChatMessageUi>, listState: LazyListState) {
    val description = stringResource(R.string.assistant_screen_conversation_description)
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = description },
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(messages, key = { it.id }) { MessageBubble(it) }
    }
}

/** Resultado parcial do STT, substituído a cada evento e removido no final (2.3). */
@Composable
private fun PartialTranscript(text: String) {
    val description = stringResource(R.string.assistant_screen_partial_description, text)
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
        style = MaterialTheme.typography.bodyLarge,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ShortcutBar(shortcut: UiShortcut, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val text = stringResource(
        when (shortcut) {
            UiShortcut.API_KEY -> R.string.assistant_screen_shortcut_api_key
            UiShortcut.MODEL_MANAGEMENT -> R.string.assistant_screen_shortcut_models
            UiShortcut.INSTALL_TTS_DATA -> R.string.assistant_screen_shortcut_tts
            UiShortcut.APP_SETTINGS -> R.string.assistant_screen_shortcut_app_settings
        },
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.assistant_screen_shortcut_dismiss))
            }
            Button(onClick = onOpen, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.assistant_screen_shortcut_open))
            }
        }
    }
}

/** Campo de texto (2.7), envio e microfone (2.1, 2.5, 14.3). */
@Composable
private fun InputBar(
    state: AssistantUiState,
    focusRequester: FocusRequester,
    onInputChanged: (String) -> Unit,
    onSendClicked: () -> Unit,
    onMicClicked: () -> Unit,
) {
    val canSend = state.sendEnabled && state.inputText.isNotBlank()
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val helperRes = when (state.micDisabledReason) {
                // 14.3: fica visível até a permissão ser concedida.
                MicDisabledReason.PERMISSION -> R.string.assistant_screen_mic_permission_helper
                MicDisabledReason.UNAVAILABLE -> R.string.assistant_screen_mic_unavailable_helper
                null -> null
            }
            helperRes?.let {
                Text(
                    text = stringResource(it),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // Estilo WhatsApp: campo arredondado e um único botão redondo à direita,
            // que mostra o microfone com o campo vazio e a seta de envio quando há texto.
            Row(verticalAlignment = Alignment.Bottom) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column {
                        TextField(
                            value = state.inputText,
                            onValueChange = { onInputChanged(it.take(AssistantUiState.MAX_INPUT_LENGTH)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                            placeholder = { Text(stringResource(R.string.assistant_screen_input_label)) },
                            maxLines = 5,
                            shape = RoundedCornerShape(28.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { if (canSend) onSendClicked() }),
                        )
                        // Contador só perto do limite, para não poluir o campo.
                        if (state.inputText.length >= AssistantUiState.MAX_INPUT_LENGTH * 8 / 10) {
                            Text(
                                text = stringResource(
                                    R.string.assistant_screen_input_counter,
                                    state.inputText.length,
                                    AssistantUiState.MAX_INPUT_LENGTH,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))

                val listening = state.voiceState == VoiceState.LISTENING
                // Durante a escuta o botão continua sendo o microfone (para parar).
                val showSend = state.inputText.isNotBlank() && !listening
                val description = stringResource(
                    when {
                        showSend -> R.string.assistant_screen_send
                        !state.micEnabled -> R.string.assistant_screen_mic_disabled
                        listening -> R.string.assistant_screen_mic_stop
                        else -> R.string.assistant_screen_mic_start
                    },
                )
                FilledIconButton(
                    onClick = if (showSend) onSendClicked else onMicClicked,
                    enabled = if (showSend) canSend else state.micEnabled,
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                    colors = if (listening) {
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        )
                    } else {
                        IconButtonDefaults.filledIconButtonColors()
                    },
                ) {
                    Crossfade(targetState = showSend, label = "inputAction") { send ->
                        Icon(if (send) SendIcon else MicIcon, contentDescription = description)
                    }
                }
            }
        }
    }
}

// Ícones do Material desenhados aqui: o projeto não depende de material-icons.
private fun materialIcon(name: String, pathData: String, autoMirror: Boolean = false): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black)).build()

private val MicIcon: ImageVector by lazy {
    materialIcon(
        "Mic",
        "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
            "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28" +
            "c3.28,-0.48 6,-3.3 6,-6.72h-1.7z",
    )
}

private val SendIcon: ImageVector by lazy {
    materialIcon("Send", "M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z", autoMirror = true)
}

private val MoreVertIcon: ImageVector by lazy {
    materialIcon(
        "MoreVert",
        "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2z" +
            "M12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z" +
            "M12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z",
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0E1A)
@Composable
private fun AssistantContentPreview() {
    KaskoTheme {
        AssistantContent(
            state = AssistantUiState(
                voiceState = VoiceState.LISTENING,
                messages = listOf(
                    ChatMessageUi(1, isUser = true, text = "Que horas são?", mode = AssistantMode.ONLINE_CLOUD),
                    ChatMessageUi(2, isUser = false, text = "São 14h30, tchê.", mode = AssistantMode.ONLINE_CLOUD),
                ),
                partialTranscript = "liga a lanter",
                shortcut = UiShortcut.INSTALL_TTS_DATA,
            ),
            onInputChanged = {},
            onSendClicked = {},
            onMicClicked = {},
            onScreenTouched = {},
            onOpenApiKey = {},
            onOpenModels = {},
            onOpenVoiceSettings = {},
            onShortcutOpen = {},
            onShortcutDismissed = {},
            onConfirmCall = {},
            onDeclineCall = {},
            onPrivacyAccepted = {},
            onPrivacyDeclined = {},
            onMessageShown = {},
            onTextFocusHandled = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0E1A)
@Composable
private fun AssistantContentEmptyPreview() {
    KaskoTheme {
        AssistantContent(
            state = AssistantUiState(micEnabled = false, micDisabledReason = MicDisabledReason.PERMISSION),
            onInputChanged = {},
            onSendClicked = {},
            onMicClicked = {},
            onScreenTouched = {},
            onOpenApiKey = {},
            onOpenModels = {},
            onOpenVoiceSettings = {},
            onShortcutOpen = {},
            onShortcutDismissed = {},
            onConfirmCall = {},
            onDeclineCall = {},
            onPrivacyAccepted = {},
            onPrivacyDeclined = {},
            onMessageShown = {},
            onTextFocusHandled = {},
        )
    }
}
