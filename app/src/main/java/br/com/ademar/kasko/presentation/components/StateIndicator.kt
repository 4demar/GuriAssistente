package br.com.ademar.kasko.presentation.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.VoiceState
import br.com.ademar.kasko.presentation.theme.KaskoTheme
import br.com.ademar.kasko.presentation.theme.kaskoColors
import kotlin.math.PI
import kotlin.math.sin

const val STATE_INDICATOR_TAG = "state_indicator"

/** Rótulo pt-BR de cada estado (13.2). */
@StringRes
fun VoiceState.labelRes(): Int = when (this) {
    VoiceState.IDLE -> R.string.state_idle
    VoiceState.LISTENING -> R.string.state_listening
    VoiceState.PROCESSING -> R.string.state_processing
    VoiceState.LOADING_MODEL -> R.string.state_loading_model
    VoiceState.SPEAKING -> R.string.state_speaking
}

/** Rótulo pt-BR exclusivo de cada modo (13.4). */
@StringRes
fun AssistantMode.labelRes(): Int = when (this) {
    AssistantMode.ONLINE_CLOUD -> R.string.mode_online_cloud
    AssistantMode.OFFLINE_EDGE -> R.string.mode_offline_edge
}

/** Forma desenhada por estado: cada estado difere em forma e/ou ritmo (13.2). */
private enum class PulseShape { BREATH, RIPPLE, ORBIT, SQUARE, BEAT }

private data class PulseSpec(val periodMillis: Int, val shape: PulseShape)

private fun VoiceState.pulseSpec(): PulseSpec = when (this) {
    VoiceState.IDLE -> PulseSpec(periodMillis = 2_400, shape = PulseShape.BREATH)
    VoiceState.LISTENING -> PulseSpec(periodMillis = 1_000, shape = PulseShape.RIPPLE)
    VoiceState.PROCESSING -> PulseSpec(periodMillis = 1_200, shape = PulseShape.ORBIT)
    VoiceState.LOADING_MODEL -> PulseSpec(periodMillis = 1_800, shape = PulseShape.SQUARE)
    VoiceState.SPEAKING -> PulseSpec(periodMillis = 500, shape = PulseShape.BEAT)
}

/** Fase usada sem animação: forma estática e legível (13.9). */
private const val STATIC_PHASE = 0.5f

/**
 * Indicador pulsante do estado de voz e do modo ativo (13.2–13.4, 13.8, 13.9, 7.3).
 *
 * - Cada [VoiceState] tem cor, forma e ritmo próprios; o rótulo do estado e o do modo ficam
 *   sempre visíveis como texto (escalável pela fonte do sistema).
 * - A troca de estado ou modo é refletida na próxima composição (bem abaixo de 300 ms).
 * - A descrição de acessibilidade informa estado e modo e muda junto com eles.
 * - Com [reducedMotion] verdadeiro, nenhuma animação roda: só cor estática e rótulos. Quando volta
 *   a falso, a animação recomeça a partir do estado atual, sem reiniciar o app nem mudar o estado.
 */
@Composable
fun StateIndicator(
    voiceState: VoiceState,
    mode: AssistantMode,
    modifier: Modifier = Modifier,
    indicatorSize: Dp = 160.dp,
    reducedMotion: Boolean = rememberReducedMotion().value,
) {
    val colors = MaterialTheme.kaskoColors
    val stateColor = colors.stateColor(voiceState)
    val modeColor = colors.modeColor(mode)
    val stateLabel = stringResource(voiceState.labelRes())
    val modeLabel = stringResource(mode.labelRes())
    val description = stringResource(R.string.state_indicator_description, stateLabel, modeLabel)

    Column(
        modifier = modifier
            .testTag(STATE_INDICATOR_TAG)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val spec = voiceState.pulseSpec()
        if (reducedMotion) {
            PulseCanvas(spec.shape, stateColor, modeColor, indicatorSize) { STATIC_PHASE }
        } else {
            // key: cada estado tem a sua transição com o próprio ritmo.
            key(voiceState) {
                val phase = rememberPulsePhase(spec.periodMillis)
                PulseCanvas(spec.shape, stateColor, modeColor, indicatorSize) { phase.value }
            }
        }
        Text(
            text = stateLabel,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = modeLabel,
            style = MaterialTheme.typography.labelLarge,
            color = modeColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun rememberPulsePhase(periodMillis: Int): State<Float> {
    val transition = rememberInfiniteTransition(label = "state_pulse")
    val spec: InfiniteRepeatableSpec<Float> = remember(periodMillis) {
        infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Restart)
    }
    return transition.animateFloat(0f, 1f, spec, label = "state_pulse_phase")
}

@Composable
private fun PulseCanvas(
    shape: PulseShape,
    stateColor: Color,
    modeColor: Color,
    diameter: Dp,
    phase: () -> Float,
) {
    // A fase é lida só na fase de desenho: o pulso redesenha sem recompor.
    Canvas(modifier = Modifier.size(diameter)) {
        val t = phase()
        drawModeRing(modeColor)
        when (shape) {
            PulseShape.BREATH -> drawBreath(t, stateColor)
            PulseShape.RIPPLE -> drawRipple(t, stateColor)
            PulseShape.ORBIT -> drawOrbit(t, stateColor)
            PulseShape.SQUARE -> drawSquare(t, stateColor)
            PulseShape.BEAT -> drawBeat(t, stateColor)
        }
    }
}

/** 0 → 1 → 0 ao longo de um ciclo. */
private fun wave(t: Float): Float = ((sin(2 * PI * t - PI / 2) + 1) / 2).toFloat()

private val DrawScope.radius: Float get() = size.minDimension / 2f

private fun DrawScope.drawModeRing(color: Color) {
    val stroke = 3.dp.toPx()
    drawCircle(color = color, radius = radius - stroke / 2, style = Stroke(width = stroke))
}

private fun DrawScope.drawBreath(t: Float, color: Color) {
    val w = wave(t)
    drawCircle(color = color.copy(alpha = 0.5f + 0.3f * w), radius = radius * 0.45f * (0.94f + 0.06f * w))
}

private fun DrawScope.drawRipple(t: Float, color: Color) {
    val stroke = 3.dp.toPx()
    for (offset in floatArrayOf(0f, 0.5f)) {
        val p = (t + offset) % 1f
        drawCircle(
            color = color.copy(alpha = 0.7f * (1f - p)),
            radius = radius * (0.42f + 0.45f * p),
            style = Stroke(width = stroke),
        )
    }
    drawCircle(color = color.copy(alpha = 0.9f), radius = radius * 0.4f)
}

private fun DrawScope.drawOrbit(t: Float, color: Color) {
    val stroke = 6.dp.toPx()
    val arcRadius = radius * 0.65f
    drawCircle(color = color.copy(alpha = 0.8f), radius = radius * 0.36f)
    drawArc(
        color = color,
        startAngle = 360f * t - 90f,
        sweepAngle = 100f,
        useCenter = false,
        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
        size = Size(arcRadius * 2, arcRadius * 2),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawSquare(t: Float, color: Color) {
    val w = wave(t)
    val side = radius * 0.9f * (0.92f + 0.08f * w)
    drawRoundRect(
        color = color.copy(alpha = 0.4f + 0.5f * w),
        topLeft = Offset(center.x - side / 2, center.y - side / 2),
        size = Size(side, side),
        cornerRadius = CornerRadius(16.dp.toPx()),
    )
}

private fun DrawScope.drawBeat(t: Float, color: Color) {
    val w = wave(t)
    drawCircle(color = color.copy(alpha = 0.25f * w), radius = radius * 0.75f)
    drawCircle(color = color.copy(alpha = 0.9f), radius = radius * 0.42f * (0.85f + 0.3f * w))
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0E1A)
@Composable
private fun StateIndicatorPreview() {
    KaskoTheme {
        StateIndicator(VoiceState.LISTENING, AssistantMode.ONLINE_CLOUD, reducedMotion = true)
    }
}
