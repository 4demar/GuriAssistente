package br.com.ademar.kasko.presentation.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ThemePreference
import br.com.ademar.kasko.domain.model.VoiceState

// Paleta escura "futurista": fundo azul-noite, ciano neon como cor primária.
private val NightBackground = Color(0xFF0A0E1A) // igual a @color/kasko_background
private val NightSurface = Color(0xFF111729)
private val NightSurfaceVariant = Color(0xFF1B2338)
private val NeonCyan = Color(0xFF00E5FF)
private val NeonViolet = Color(0xFFB388FF)
private val NeonAmber = Color(0xFFFFB300)
private val OnNight = Color(0xFFE3E8F5)
private val OnNightMuted = Color(0xFF9AA4BF)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFF97F0FF),
    secondary = NeonViolet,
    onSecondary = Color(0xFF2A0A5C),
    secondaryContainer = Color(0xFF3D2470),
    onSecondaryContainer = Color(0xFFE9DDFF),
    tertiary = NeonAmber,
    onTertiary = Color(0xFF3F2E00),
    background = NightBackground,
    onBackground = OnNight,
    surface = NightSurface,
    onSurface = OnNight,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = OnNightMuted,
    surfaceContainer = NightSurface,
    surfaceContainerHigh = NightSurfaceVariant,
    surfaceContainerHighest = Color(0xFF242D45),
    outline = Color(0xFF3A4560),
    error = Color(0xFFFF6E6E),
    onError = Color(0xFF4A0000),
)

private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF006874),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF97F0FF),
    onPrimaryContainer = Color(0xFF001F24),
    secondary = Color(0xFF6A4FB0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9DDFF),
    onSecondaryContainer = Color(0xFF22005D),
    tertiary = Color(0xFF7A5900),
    background = Color(0xFFF5FAFC),
    onBackground = Color(0xFF171D1E),
    surface = Color(0xFFF5FAFC),
    onSurface = Color(0xFF171D1E),
    surfaceVariant = Color(0xFFDBE4E6),
    onSurfaceVariant = Color(0xFF3F484A),
)

/**
 * Cores próprias do Kasko, fora do [ColorScheme] do Material 3.
 *
 * [onlineCloud] e [offlineEdge] são exclusivas de cada [AssistantMode] (13.4); as cores de estado
 * diferenciam os 5 estados do State_Indicator (13.2), também com animação desligada (13.9).
 */
@Immutable
data class KaskoColors(
    val onlineCloud: Color,
    val offlineEdge: Color,
    val idle: Color,
    val listening: Color,
    val processing: Color,
    val loadingModel: Color,
    val speaking: Color,
    val userBubble: Color,
    val onUserBubble: Color,
    val assistantBubble: Color,
    val onAssistantBubble: Color,
) {
    fun modeColor(mode: AssistantMode): Color = when (mode) {
        AssistantMode.ONLINE_CLOUD -> onlineCloud
        AssistantMode.OFFLINE_EDGE -> offlineEdge
    }

    fun stateColor(state: VoiceState): Color = when (state) {
        VoiceState.IDLE -> idle
        VoiceState.LISTENING -> listening
        VoiceState.PROCESSING -> processing
        VoiceState.LOADING_MODEL -> loadingModel
        VoiceState.SPEAKING -> speaking
    }
}

internal val DarkKaskoColors = KaskoColors(
    onlineCloud = NeonCyan,
    offlineEdge = NeonAmber,
    idle = Color(0xFF5C6B8A),
    listening = Color(0xFF00E676),
    processing = NeonViolet,
    loadingModel = Color(0xFFFF9100),
    speaking = Color(0xFF40C4FF),
    userBubble = Color(0xFF004F58),
    onUserBubble = Color(0xFFE0FBFF),
    assistantBubble = NightSurfaceVariant,
    onAssistantBubble = OnNight,
)

internal val LightKaskoColors = KaskoColors(
    onlineCloud = Color(0xFF00838F),
    offlineEdge = Color(0xFFB26A00),
    idle = Color(0xFF6B7A90),
    listening = Color(0xFF00A152),
    processing = Color(0xFF6A4FB0),
    loadingModel = Color(0xFFD45F00),
    speaking = Color(0xFF0277BD),
    userBubble = Color(0xFFCFF6FB),
    onUserBubble = Color(0xFF001F24),
    assistantBubble = Color(0xFFE6ECEF),
    onAssistantBubble = Color(0xFF171D1E),
)

val LocalKaskoColors = staticCompositionLocalOf { DarkKaskoColors }

/** Cores do Kasko no tema atual. */
val MaterialTheme.kaskoColors: KaskoColors
    @Composable
    @ReadOnlyComposable
    get() = LocalKaskoColors.current

/** Cor exclusiva do [mode] no tema atual (13.4). */
@Composable
@ReadOnlyComposable
fun modeColor(mode: AssistantMode): Color = LocalKaskoColors.current.modeColor(mode)

/** Tema escuro quando não há preferência salva, ignorando o tema do sistema (13.1). */
fun ThemePreference?.isDark(): Boolean = this != ThemePreference.LIGHT

/**
 * Tema do app. Sem preferência salva ([themePreference] nulo) usa o tema escuro, independente
 * da configuração do sistema (13.1). Não usa cores dinâmicas para manter a identidade visual.
 */
@Composable
fun KaskoTheme(
    themePreference: ThemePreference? = null,
    content: @Composable () -> Unit,
) {
    val dark = themePreference.isDark()
    CompositionLocalProvider(LocalKaskoColors provides if (dark) DarkKaskoColors else LightKaskoColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            content = content,
        )
    }
}
