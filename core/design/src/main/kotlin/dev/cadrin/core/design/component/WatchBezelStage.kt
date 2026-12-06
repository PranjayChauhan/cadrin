package dev.cadrin.core.design.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import dev.cadrin.core.design.theme.CadrinTheme

/**
 * Precision 1:1 circular instrument bezel stage representing the 466x466 watch display,
 * with an integrated [PulseRing] telemetry halo.
 */
@Composable
fun WatchBezelStage(
    ringMode: PulseRingMode,
    modifier: Modifier = Modifier,
    diameter: Dp = CadrinTheme.spacing.bezelHeroSize,
    showCrown: Boolean = false,
    screenContent: @Composable BoxScope.() -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes

    Box(
        modifier = modifier.size(diameter),
        contentAlignment = Alignment.Center,
    ) {
        PulseRing(
            mode = ringMode,
            modifier = Modifier.fillMaxSize(),
        )

        // Matte machined circular watch bezel
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(spacing.sm),
        ) {
            val radius = minOf(size.width, size.height) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            if (showCrown) {
                rotate(degrees = -30f, pivot = center) {
                    val crownWidth = radius * 0.14f
                    val crownHeight = radius * 0.24f
                    drawRoundRect(
                        color = colors.bezelCrown,
                        topLeft = Offset(
                            x = center.x + radius - crownWidth * 0.35f,
                            y = center.y - crownHeight / 2f,
                        ),
                        size = Size(crownWidth, crownHeight),
                        cornerRadius = CornerRadius(crownWidth * 0.4f, crownWidth * 0.4f),
                    )
                }
            }

            // Outer chamfered bezel
            drawCircle(
                color = colors.bezelOuter,
                radius = radius,
                center = center,
            )
            drawCircle(
                color = colors.borderActive,
                radius = radius - 1f,
                center = center,
                style = Stroke(width = spacing.hairline.toPx()),
            )
            // Inner recessed screen well
            drawCircle(
                color = colors.bezelInner,
                radius = radius * 0.90f,
                center = center,
            )
        }

        // Clipped live watch display viewport (always OLED black regardless of phone theme)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(spacing.lg)
                .clip(shapes.pill)
                .background(colors.bezelScreenCanvas),
            contentAlignment = Alignment.Center,
            content = screenContent,
        )
    }
}
