package dev.cadrin.core.design.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.theme.CadrinTheme

/**
 * Hairline-bordered instrument module container (no heavy drop shadows).
 */
@Composable
fun InstrumentCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    indexLabel: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shapes.module,
        color = colors.panel,
        border = BorderStroke(spacing.hairline, colors.borderHairline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (title != null || indexLabel != null || trailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    if (indexLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.micro)
                                .background(colors.signalPrimary.copy(alpha = 0.12f))
                                .padding(horizontal = spacing.xs, vertical = spacing.xxs / 2),
                        ) {
                            Text(
                                text = indexLabel.uppercase(),
                                style = typography.labelEngraved,
                                color = colors.signalPrimary,
                            )
                        }
                    }
                    if (title != null) {
                        Text(
                            text = title.uppercase(),
                            style = typography.labelEngraved,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    trailing?.invoke()
                }
            }
            content()
        }
    }
}

enum class TactileButtonTone {
    SIGNAL,
    MONOCHROME,
    GHOST,
}

/**
 * Primary capsule action button with spring detent press-scale, haptic click,
 * and optional inline dot-matrix busy indicator.
 */
@Composable
fun TactileActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    tone: TactileButtonTone = TactileButtonTone.SIGNAL,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val motion = CadrinTheme.motion
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !busy) motion.pressScale else 1f,
        animationSpec = motion.snapSpring(),
        label = "tactile_button_scale",
    )

    val containerColor = when (tone) {
        TactileButtonTone.SIGNAL -> if (enabled) colors.signalPrimary else colors.recessed
        TactileButtonTone.MONOCHROME -> if (enabled) colors.inkPrimary else colors.recessed
        TactileButtonTone.GHOST -> colors.panel
    }
    val contentColor = when (tone) {
        TactileButtonTone.SIGNAL -> if (enabled) colors.signalOnPrimary else colors.inkTertiary
        TactileButtonTone.MONOCHROME -> if (enabled) colors.canvas else colors.inkTertiary
        TactileButtonTone.GHOST -> if (enabled) colors.inkPrimary else colors.inkTertiary
    }
    val borderColor = when (tone) {
        TactileButtonTone.GHOST -> colors.borderActive
        else -> Color.Transparent
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.buttonHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shapes.pill)
            .background(containerColor)
            .border(spacing.hairline, borderColor, shapes.pill)
            .clickable(
                enabled = enabled && !busy,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics?.mechanicalClick()
                    onClick()
                },
            )
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (busy) {
                DotMatrixCanvas(
                    pattern = DotMatrixPattern.THINKING,
                    gridSize = 5,
                    size = spacing.lg,
                    activeColor = contentColor,
                    accentColor = contentColor,
                    inactiveColor = contentColor.copy(alpha = 0.2f),
                )
            }
            Text(
                text = label,
                style = typography.titleCard,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

enum class TelemetryStatus {
    ONLINE,
    ACTIVE,
    WARNING,
    ERROR,
    IDLE,
}

@Composable
fun TelemetryChip(
    text: String,
    status: TelemetryStatus,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    val dotColor = when (status) {
        TelemetryStatus.ONLINE -> colors.statusOk
        TelemetryStatus.ACTIVE -> colors.signalPrimary
        TelemetryStatus.WARNING -> colors.statusWarn
        TelemetryStatus.ERROR -> colors.statusError
        TelemetryStatus.IDLE -> colors.inkTertiary
    }

    Row(
        modifier = modifier
            .clip(shapes.pill)
            .background(dotColor.copy(alpha = 0.12f))
            .border(spacing.hairline, dotColor.copy(alpha = 0.30f), shapes.pill)
            .padding(horizontal = spacing.sm, vertical = spacing.xxs + spacing.hairline),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs - spacing.xxs / 2),
    ) {
        Box(
            modifier = Modifier
                .size(spacing.xs - spacing.xxs / 2)
                .clip(shapes.pill)
                .background(dotColor),
        )
        Text(
            text = text.uppercase(),
            style = typography.labelEngraved,
            color = colors.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Segmented hardware meter (Teenage Engineering style) for ~9 MB storage or battery telemetry.
 */
@Composable
fun EngravedMeter(
    fraction: Float,
    modifier: Modifier = Modifier,
    segments: Int = 20,
    warningThreshold: Float = 0.80f,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val clamped = fraction.coerceIn(0f, 1f)
    val litCount = (clamped * segments).toInt().coerceIn(0, segments)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until segments) {
            val isLit = i < litCount
            val segColor = when {
                !isLit -> colors.recessed
                clamped >= warningThreshold && i >= (segments * warningThreshold).toInt() -> colors.signalPrimary
                else -> colors.inkPrimary
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(spacing.sm)
                    .clip(shapes.micro)
                    .background(segColor),
            )
        }
    }
}

/**
 * Compact mono quality badge (e.g., "60HZ · 184KB · LOW").
 */
@Composable
fun QualityBadge(
    fpsLabel: String,
    sizeLabel: String,
    batteryLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Row(
        modifier = modifier
            .clip(shapes.pill)
            .background(colors.recessed)
            .border(spacing.hairline, colors.borderHairline, shapes.pill)
            .padding(horizontal = spacing.sm, vertical = spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs - spacing.xxs / 2),
    ) {
        Text(text = fpsLabel, style = typography.labelEngraved, color = colors.statusOk)
        Text(text = "·", style = typography.labelEngraved, color = colors.inkTertiary)
        Text(text = sizeLabel, style = typography.labelEngraved, color = colors.inkPrimary)
        Text(text = "·", style = typography.labelEngraved, color = colors.inkTertiary)
        Text(text = batteryLabel, style = typography.labelEngraved, color = colors.inkSecondary)
    }
}

@Composable
fun MetricColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        Text(
            text = label.uppercase(),
            style = typography.labelEngraved,
            color = colors.inkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = typography.metricTabular,
            color = if (highlight) colors.signalPrimary else colors.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(spacing.hairline)
            .background(colors.borderHairline),
    )
}
