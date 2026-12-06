package dev.cadrin.core.design.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.cadrin.core.design.theme.CadrinTheme
import kotlin.math.PI
import kotlin.math.sin

enum class DotMatrixPattern {
    DIAL,
    SCANNING,
    THINKING,
    CONNECTED,
    ERROR,
}

/**
 * Pure Compose Canvas LED dot-matrix motif.
 * Zero Lottie/bitmap overhead, 60/120 fps friendly, honors [CadrinTheme.motion.reducedMotion].
 */
@Composable
fun DotMatrixCanvas(
    pattern: DotMatrixPattern,
    modifier: Modifier = Modifier,
    gridSize: Int = 7,
    size: Dp = CadrinTheme.spacing.xxl,
    activeColor: Color = CadrinTheme.colors.inkPrimary,
    accentColor: Color = CadrinTheme.colors.signalPrimary,
    inactiveColor: Color = CadrinTheme.colors.recessed,
) {
    val motion = CadrinTheme.motion
    val phase = if (motion.reducedMotion || pattern == DotMatrixPattern.CONNECTED || pattern == DotMatrixPattern.ERROR) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "dot_matrix")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = motion.pulsePeriodMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "dot_phase",
        )
        value
    }

    Canvas(modifier = modifier.size(size)) {
        val cellW = this.size.width / gridSize
        val cellH = this.size.height / gridSize
        val radius = minOf(cellW, cellH) * 0.34f
        val center = (gridSize - 1) / 2f

        for (row in 0 until gridSize) {
            for (col in 0 until gridSize) {
                val centerOffset = Offset(
                    x = (col + 0.5f) * cellW,
                    y = (row + 0.5f) * cellH,
                )
                val (lit, useAccent) = evaluateDot(
                    pattern = pattern,
                    row = row,
                    col = col,
                    center = center,
                    phase = phase,
                )
                val color = when {
                    lit <= 0.05f -> inactiveColor
                    useAccent -> accentColor.copy(alpha = lit.coerceIn(0.15f, 1f))
                    else -> activeColor.copy(alpha = lit.coerceIn(0.15f, 1f))
                }
                drawCircle(color = color, radius = radius, center = centerOffset)
            }
        }
    }
}

private fun evaluateDot(
    pattern: DotMatrixPattern,
    row: Int,
    col: Int,
    center: Float,
    phase: Float,
): Pair<Float, Boolean> {
    val dx = col - center
    val dy = row - center
    val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
    val maxR = center

    return when (pattern) {
        DotMatrixPattern.DIAL -> {
            val isRing = kotlin.math.abs(dist - maxR) <= 0.65f
            val isTopIndex = col == center.toInt() && row == 0
            val isCenter = col == center.toInt() && row == center.toInt()
            val isHand = (row == center.toInt() - 1 && col == center.toInt() + 1)
            when {
                isTopIndex -> 1f to true
                isCenter || isHand -> 1f to false
                isRing -> 0.85f to false
                else -> 0f to false
            }
        }

        DotMatrixPattern.SCANNING -> {
            val waveRadius = phase * (maxR + 1.2f)
            val delta = kotlin.math.abs(dist - waveRadius)
            val intensity = (1f - delta / 1.3f).coerceIn(0f, 1f)
            val isCenter = col == center.toInt() && row == center.toInt()
            if (isCenter) 1f to true else intensity to false
        }

        DotMatrixPattern.THINKING -> {
            val wave = ((sin((col * 0.85f + row * 0.45f - phase * 2f * PI)) + 1.0) * 0.5).toFloat()
            val highlight = row == center.toInt() && col == ((phase * 7f).toInt() % 7)
            if (highlight) 1f to true else (wave * 0.9f) to false
        }

        DotMatrixPattern.CONNECTED -> {
            // Crisp checkmark on 7x7 grid
            val isCheck = (row == 4 && col == 1) ||
                (row == 5 && col == 2) ||
                (row == 4 && col == 3) ||
                (row == 3 && col == 4) ||
                (row == 2 && col == 5)
            val isHalo = kotlin.math.abs(dist - maxR) <= 0.55f
            when {
                isCheck -> 1f to true
                isHalo -> 0.45f to false
                else -> 0f to false
            }
        }

        DotMatrixPattern.ERROR -> {
            val isCross = (row in 1..5 && (row == col || row + col == 6))
            if (isCross) 1f to true else 0f to false
        }
    }
}
