package dev.cadrin.core.design.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import dev.cadrin.core.design.theme.CadrinTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

sealed interface PulseRingMode {
    data object Idle : PulseRingMode
    data object Scanning : PulseRingMode
    data class Progress(val fraction: Float) : PulseRingMode
    data object Thinking : PulseRingMode
    data object LockedIn : PulseRingMode
    data object Error : PulseRingMode
}

/**
 * Glyph-inspired 12-segment precision LED halo rendered around [WatchBezelStage].
 * Each segment corresponds to an hour index; 12 o'clock pulses in Signal Red on active telemetry.
 */
@Composable
fun PulseRing(
    mode: PulseRingMode,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = CadrinTheme.spacing.xxs,
) {
    val colors = CadrinTheme.colors
    val motion = CadrinTheme.motion

    val animatedProgress by animateFloatAsState(
        targetValue = when (mode) {
            is PulseRingMode.Progress -> mode.fraction.coerceIn(0f, 1f)
            PulseRingMode.LockedIn -> 1f
            else -> 0f
        },
        animationSpec = motion.panelSpring(),
        label = "pulse_ring_progress",
    )

    val sweepPhase = if (motion.reducedMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "pulse_ring")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = motion.pulsePeriodMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pulse_ring_sweep",
        )
        value
    }

    Canvas(modifier = modifier) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx * 1.5f
        val diameter = minOf(size.width, size.height) - inset * 2f
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)
        val segmentCount = 12
        val gapDegrees = 8f
        val sweepDegrees = (360f / segmentCount) - gapDegrees

        for (index in 0 until segmentCount) {
            val startAngle = -90f + index * (360f / segmentCount) + gapDegrees / 2f - (360f / segmentCount) / 2f
            val (color, alpha) = when (mode) {
                PulseRingMode.Idle -> colors.borderHairline to 0.7f
                PulseRingMode.Scanning -> {
                    val dist = ((index - sweepPhase + 12f) % 12f).let { minOf(it, 12f - it) }
                    val tail = (1f - dist / 3.2f).coerceIn(0.14f, 1f)
                    val segColor = if (index == 0) colors.signalPrimary else colors.inkPrimary
                    segColor to tail
                }
                is PulseRingMode.Progress -> {
                    val filled = (index.toFloat() / segmentCount) < animatedProgress
                    val segColor = if (filled && index == 0) colors.signalPrimary else if (filled) colors.inkPrimary else colors.borderHairline
                    segColor to if (filled) 1f else 0.35f
                }
                PulseRingMode.Thinking -> {
                    val wave = ((sin((index * 0.6f - sweepPhase * 0.52f) * PI / 2.0) + 1.0) * 0.5).toFloat()
                    colors.signalPrimary to (0.18f + wave * 0.82f)
                }
                PulseRingMode.LockedIn -> {
                    val segColor = if (index == 0) colors.signalPrimary else colors.statusOk
                    segColor to 0.92f
                }
                PulseRingMode.Error -> colors.statusError to 0.9f
            }

            drawArc(
                color = color.copy(alpha = alpha),
                startAngle = startAngle,
                sweepAngle = sweepDegrees,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Butt),
            )
        }

        // Tactile 12 o'clock registration dot outside the ring
        val dotAngleRad = -PI / 2.0
        val r = diameter / 2f + strokePx * 0.25f
        val cx = size.width / 2f + (cos(dotAngleRad) * r).toFloat()
        val cy = size.height / 2f + (sin(dotAngleRad) * r).toFloat()
        val indicatorColor = when (mode) {
            PulseRingMode.Error -> colors.statusError
            PulseRingMode.LockedIn -> colors.signalPrimary
            PulseRingMode.Idle -> colors.borderActive
            else -> colors.signalPrimary
        }
        drawCircle(
            color = indicatorColor,
            radius = strokePx * 0.72f,
            center = Offset(cx, cy),
        )
    }
}
