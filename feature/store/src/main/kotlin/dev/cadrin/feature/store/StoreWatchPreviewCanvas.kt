package dev.cadrin.feature.store

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.model.MediaDeckState
import dev.cadrin.core.model.NavManeuver
import dev.cadrin.core.model.NavTurnState
import dev.cadrin.core.model.WatchPreviewKind
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.model.WatchStorageBreakdown
import dev.cadrin.core.model.WeatherSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-honest 466x466-proportioned circular watch preview renderer for every curated app.
 * Always renders onto the OLED bezel palette so previews stay accurate in both Dark and Light modes.
 * Compact thumbnails freeze motion to keep scrolling locked at 120 fps.
 */
@Composable
fun StoreWatchPreviewCanvas(
    previewKind: WatchPreviewKind,
    navState: NavTurnState,
    mediaState: MediaDeckState,
    weatherState: WeatherSnapshot,
    storageBreakdown: WatchStorageBreakdown,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion

    val animate = !compact && !motion.reducedMotion
    val phase: Float = if (animate) {
        val transition = rememberInfiniteTransition(label = "store_watch_preview")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = motion.pulsePeriodMs * 2, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "store_preview_phase",
        )
        value
    } else {
        0.25f
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val unit = minOf(size.width, size.height) / 466f
            val center = Offset(size.width / 2f, size.height / 2f)

            when (previewKind) {
                WatchPreviewKind.AI_AGENT -> drawAiAgentPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )

                WatchPreviewKind.AI_GEMINI -> drawAiBrandPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    accent = Color(0xFF68A4FF),
                    secondary = Color(0xFF9B72CB),
                )

                WatchPreviewKind.AI_CHATGPT -> drawAiBrandPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    accent = Color(0xFF10A37F),
                    secondary = Color(0xFF34D399),
                )

                WatchPreviewKind.AI_CLAUDE -> drawAiBrandPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    accent = Color(0xFFD97757),
                    secondary = Color(0xFFF5BA92),
                )

                WatchPreviewKind.TURN_BY_TURN -> drawTurnByTurnPreview(
                    center = center,
                    unit = unit,
                    maneuver = if (navState.active) navState.maneuver else NavManeuver.RIGHT,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )

                WatchPreviewKind.WHATSAPP -> drawQuickReplyPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    recessed = Color(0xFF0E2116),
                    signal = Color(0xFF25D366),
                )

                WatchPreviewKind.TELEGRAM -> drawQuickReplyPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    recessed = Color(0xFF0E1D2B),
                    signal = Color(0xFF2AABEE),
                )

                WatchPreviewKind.WEATHER_RADAR -> drawWeatherDialPreview(
                    center = center,
                    unit = unit,
                    precipFraction = (weatherState.precipChancePct / 100f).coerceIn(0.08f, 1f),
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )

                WatchPreviewKind.STORAGE_CLEANER -> drawStorageRingPreview(
                    center = center,
                    unit = unit,
                    usedFraction = storageBreakdown.usedFraction,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                    ok = colors.statusOk,
                )

                WatchPreviewKind.PONG_60HZ -> drawPongPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    signal = colors.bezelScreenSignal,
                )

                WatchPreviewKind.ORBIT_DODGE -> drawOrbitDodgePreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    muted = colors.bezelScreenInkTertiary,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )

                WatchPreviewKind.PULSE_GRID -> drawPulseGridPreview(
                    center = center,
                    unit = unit,
                    phase = phase,
                    ink = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )
            }
        }

        if (!compact) {
            when (previewKind) {
                WatchPreviewKind.AI_AGENT -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = "OPENCODE",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenSignal,
                    )
                    Text(
                        text = "AGENT READY",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "BLE ABI 1.1",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                }

                WatchPreviewKind.AI_GEMINI -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = "Gemini",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "Tap or Voice Ask",
                        style = typography.labelEngraved,
                        color = Color(0xFF68A4FF),
                    )
                }

                WatchPreviewKind.AI_CHATGPT -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = "ChatGPT",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "Tap or Voice Ask",
                        style = typography.labelEngraved,
                        color = Color(0xFF10A37F),
                    )
                }

                WatchPreviewKind.AI_CLAUDE -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = "Claude",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "Tap or Voice Ask",
                        style = typography.labelEngraved,
                        color = Color(0xFFD97757),
                    )
                }

                WatchPreviewKind.TURN_BY_TURN -> Column(
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                    modifier = Modifier.padding(start = spacing.xxl + spacing.md, end = spacing.lg, bottom = spacing.lg),
                ) {
                    Text(
                        text = if (navState.active) navState.distanceLabel else "250 M",
                        style = typography.displaySection,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = if (navState.active) navState.instruction else "Turn right on High St.",
                        style = typography.bodyCompact,
                        color = colors.bezelScreenInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (navState.active) "${navState.etaLabel} · ${navState.distanceLabel}" else "9 min · 1.4 km",
                        style = typography.labelEngraved,
                        color = Color(0xFFFF4420),
                        maxLines = 1,
                    )
                }

                WatchPreviewKind.WHATSAPP -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                    modifier = Modifier.padding(horizontal = spacing.lg),
                ) {
                    Text(
                        text = "WHATSAPP",
                        style = typography.labelEngraved,
                        color = Color(0xFF25D366),
                    )
                    Text(
                        text = "On my way",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "Tap to reply",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                }

                WatchPreviewKind.TELEGRAM -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                    modifier = Modifier.padding(horizontal = spacing.lg),
                ) {
                    Text(
                        text = "TELEGRAM",
                        style = typography.labelEngraved,
                        color = Color(0xFF2AABEE),
                    )
                    Text(
                        text = "Got it!",
                        style = typography.titleCard,
                        color = colors.bezelScreenInk,
                        maxLines = 1,
                    )
                    Text(
                        text = "Tap to reply",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                }

                WatchPreviewKind.WEATHER_RADAR -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                    modifier = Modifier.padding(top = spacing.lg),
                ) {
                    Text(
                        text = "${weatherState.tempC}°",
                        style = typography.displayHero,
                        color = colors.bezelScreenInk,
                    )
                    Text(
                        text = "${weatherState.conditionLabel} · ${weatherState.windKmh} km/h",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                        maxLines = 1,
                    )
                }

                WatchPreviewKind.STORAGE_CLEANER -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                    modifier = Modifier.padding(bottom = spacing.md),
                ) {
                    Text(
                        text = "Storage",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                    Text(
                        text = WatchStorageAnalyzer.formatBytes(storageBreakdown.freeBytes),
                        style = typography.displaySection,
                        color = colors.bezelScreenInk,
                    )
                    Text(
                        text = "${storageBreakdown.usedSlots}/${storageBreakdown.totalSlots} slots free",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenSignal,
                    )
                }

                WatchPreviewKind.PONG_60HZ -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = spacing.lg),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "04   03",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInk,
                    )
                    Text(
                        text = "60 HZ",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkTertiary,
                    )
                }

                WatchPreviewKind.ORBIT_DODGE -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "042",
                        style = typography.displaySection,
                        color = colors.bezelScreenInk,
                    )
                    Text(
                        text = "ORBIT",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenSignal,
                    )
                }

                WatchPreviewKind.PULSE_GRID -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = spacing.md),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text(
                        text = "LVL 06",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawTurnByTurnPreview(
    center: Offset,
    unit: Float,
    maneuver: NavManeuver,
    phase: Float,
    ink: Color,
    recessed: Color,
    signal: Color,
) {
    val orangeRed = Color(0xFFFF4420)
    val arcR = 208f * unit
    val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
    val arcSize = Size(arcR * 2f, arcR * 2f)

    // Subtle background bezel track (top clock gap kept clear)
    drawArc(
        color = Color(0xFF393939),
        startAngle = 305f,
        sweepAngle = 290f,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = 5f * unit, cap = StrokeCap.Round),
    )
    // Glowing orange-red progress arc
    drawArc(
        color = orangeRed,
        startAngle = 305f,
        sweepAngle = 228f,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = 7f * unit, cap = StrokeCap.Round),
    )

    // Left column glowing dot-matrix turn arrow
    val ax = center.x - 108f * unit
    val ay = center.y - 68f * unit
    val dotR = 3.2f * unit
    val arrowPts = when (maneuver) {
        NavManeuver.LEFT, NavManeuver.SLIGHT_LEFT -> listOf(
            0f to 36f, 0f to 24f, 0f to 12f, 0f to 0f,
            -12f to -4f, -24f to -4f, -36f to -4f,
            -24f to -16f, -24f to 8f,
        )
        else -> listOf(
            -16f to 36f, -16f to 24f, -16f to 12f, -16f to 0f,
            -4f to -4f, 8f to -4f, 20f to -4f,
            8f to -16f, 8f to 8f,
        )
    }
    arrowPts.forEach { (dx, dy) ->
        drawCircle(color = orangeRed.copy(alpha = 0.32f), radius = dotR * 1.9f, center = Offset(ax + dx * unit, ay + dy * unit))
        drawCircle(color = orangeRed, radius = dotR, center = Offset(ax + dx * unit, ay + dy * unit))
    }

    // Winding dotted route trail with live glowing orange node
    val trailPts = listOf(
        -12f to 18f, -4f to 28f, 4f to 40f, -8f to 52f, -22f to 62f,
        -10f to 74f, 4f to 84f, -8f to 96f,
    )
    val pulse = 0.72f + 0.28f * sin(phase * 2f * PI).toFloat()
    trailPts.forEachIndexed { idx, (dx, dy) ->
        val p = Offset(ax + dx * unit, ay + (34f + dy) * unit)
        if (idx == 2) {
            drawCircle(color = orangeRed.copy(alpha = 0.4f * pulse), radius = 8f * unit, center = p)
            drawCircle(color = orangeRed, radius = 4f * unit, center = p)
        } else {
            drawCircle(color = Color(0xFF6E6E6E), radius = 2.2f * unit, center = p)
        }
    }

    // Bottom Signal Red STOP pill
    drawRoundRect(
        color = Color(0xFFD71921),
        topLeft = Offset(center.x - 74f * unit, center.y + 114f * unit),
        size = Size(148f * unit, 44f * unit),
        cornerRadius = CornerRadius(22f * unit, 22f * unit),
    )
    drawRoundRect(
        color = ink,
        topLeft = Offset(center.x - 36f * unit, center.y + 130f * unit),
        size = Size(12f * unit, 12f * unit),
        cornerRadius = CornerRadius(2f * unit, 2f * unit),
    )
}

private fun DrawScope.drawQuickReplyPreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    muted: Color,
    recessed: Color,
    signal: Color,
) {
    // 36-dot perimeter notification ring
    val rimR = 204f * unit
    val activeIdx = (phase * 36f).toInt() % 36
    for (i in 0 until 36) {
        val rad = (i * 10.0 - 90.0) * PI / 180.0
        val pt = Offset(center.x + cos(rad).toFloat() * rimR, center.y + sin(rad).toFloat() * rimR)
        val dist = minOf(abs(i - activeIdx), 36 - abs(i - activeIdx))
        val col = when {
            dist == 0 -> signal
            dist <= 2 -> ink
            else -> muted.copy(alpha = 0.45f)
        }
        drawCircle(color = col, radius = if (dist == 0) 6.5f * unit else 3.2f * unit, center = pt)
    }

    // Pill containers hinting quick reply slots
    drawRoundRect(
        color = recessed,
        topLeft = Offset(center.x - 122f * unit, center.y - 98f * unit),
        size = Size(244f * unit, 44f * unit),
        cornerRadius = CornerRadius(22f * unit, 22f * unit),
    )
    drawRoundRect(
        color = recessed,
        topLeft = Offset(center.x - 102f * unit, center.y + 62f * unit),
        size = Size(204f * unit, 40f * unit),
        cornerRadius = CornerRadius(20f * unit, 20f * unit),
    )
}

private fun DrawScope.drawWeatherDialPreview(
    center: Offset,
    unit: Float,
    precipFraction: Float,
    phase: Float,
    ink: Color,
    muted: Color,
    recessed: Color,
    signal: Color,
) {
    // Borderless Nothing dot-matrix sun cluster at upper quadrant (zero bezel ring/box)
    val sunCenter = Offset(center.x, center.y - 84f * unit)
    drawCircle(color = signal, radius = 10f * unit, center = sunCenter)
    val pulseScale = 1f + 0.08f * sin(phase * 2f * PI).toFloat()
    for (i in 0 until 8) {
        val rad = (i * 45.0) * PI / 180.0
        val r = 24f * unit * pulseScale
        val pt = Offset(sunCenter.x + cos(rad).toFloat() * r, sunCenter.y + sin(rad).toFloat() * r)
        drawCircle(color = ink, radius = 4.5f * unit, center = pt)
    }

    // Subtle rain indicator dots & bottom #292929 Sync pill
    val rainCols = 3
    for (i in 0 until rainCols) {
        val active = precipFraction >= (i + 1) * 0.25f
        drawCircle(
            color = if (active) signal else muted.copy(alpha = 0.4f),
            radius = 4f * unit,
            center = Offset(center.x + (i - 1) * 18f * unit, center.y + 86f * unit),
        )
    }
    drawRoundRect(
        color = recessed,
        topLeft = Offset(center.x - 66f * unit, center.y + 118f * unit),
        size = Size(132f * unit, 38f * unit),
        cornerRadius = CornerRadius(19f * unit, 19f * unit),
    )
}

private fun DrawScope.drawStorageRingPreview(
    center: Offset,
    unit: Float,
    usedFraction: Float,
    ink: Color,
    recessed: Color,
    signal: Color,
    ok: Color,
) {
    // 2x8 Nothing dot-matrix slot indicator at upper dial (matches Flash Vault watch UI)
    val totalDots = 16
    val litDots = (usedFraction.coerceIn(0f, 1f) * totalDots).toInt().coerceAtLeast(1)
    val pitch = 24f * unit
    val startX = center.x - 3.5f * pitch
    val startY = center.y - 98f * unit
    for (i in 0 until totalDots) {
        val r = i / 8
        val c = i % 8
        val col = if (i < litDots) signal else recessed
        drawCircle(
            color = col,
            radius = 6f * unit,
            center = Offset(startX + c * pitch, startY + r * 26f * unit),
        )
    }
    drawRoundRect(
        color = recessed,
        topLeft = Offset(center.x - 66f * unit, center.y + 118f * unit),
        size = Size(132f * unit, 38f * unit),
        cornerRadius = CornerRadius(19f * unit, 19f * unit),
    )
}

private fun DrawScope.drawPongPreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    muted: Color,
    signal: Color,
) {
    // Dotted center net
    for (step in -6..6) {
        drawCircle(
            color = muted.copy(alpha = 0.55f),
            radius = 3.5f * unit,
            center = Offset(center.x, center.y + step * 24f * unit),
        )
    }

    // Smooth oscillating ball & paddles
    val ballT = sin(phase * 2f * PI).toFloat()
    val ballY = cos(phase * 4f * PI).toFloat() * 78f * unit
    val ballX = center.x + ballT * 116f * unit
    val leftPaddleY = center.y + ballY * 0.7f
    val rightPaddleY = center.y - ballY * 0.55f

    drawRoundRect(
        color = ink,
        topLeft = Offset(center.x - 142f * unit, leftPaddleY - 40f * unit),
        size = Size(14f * unit, 80f * unit),
        cornerRadius = CornerRadius(4f * unit, 4f * unit),
    )
    drawRoundRect(
        color = ink,
        topLeft = Offset(center.x + 128f * unit, rightPaddleY - 40f * unit),
        size = Size(14f * unit, 80f * unit),
        cornerRadius = CornerRadius(4f * unit, 4f * unit),
    )
    drawCircle(
        color = signal,
        radius = 12f * unit,
        center = Offset(ballX, center.y + ballY),
    )
}

private fun DrawScope.drawOrbitDodgePreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    muted: Color,
    recessed: Color,
    signal: Color,
) {
    val orbitR = 148f * unit
    drawCircle(color = recessed, radius = 198f * unit, center = center, style = Stroke(width = 3f * unit))
    drawCircle(color = muted, radius = orbitR, center = center, style = Stroke(width = 4f * unit))

    // Player blip orbiting smoothly
    val playerAngle = (phase * 360.0 - 90.0) * PI / 180.0
    val px = center.x + cos(playerAngle).toFloat() * orbitR
    val py = center.y + sin(playerAngle).toFloat() * orbitR
    drawCircle(color = signal, radius = 13f * unit, center = Offset(px, py))

    // Incoming geometric debris markers
    listOf(35.0, 155.0, 265.0).forEachIndexed { idx, deg ->
        val rad = deg * PI / 180.0
        val r = (196f - ((phase * 90f + idx * 32f) % 90f)) * unit
        drawCircle(
            color = ink,
            radius = 7f * unit,
            center = Offset(center.x + cos(rad).toFloat() * r, center.y + sin(rad).toFloat() * r),
        )
    }
}

private fun DrawScope.drawPulseGridPreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    recessed: Color,
    signal: Color,
) {
    val activeCell = (phase * 9f).toInt() % 9
    val secondaryCell = (activeCell + 4) % 9
    val pitch = 68f * unit
    val cellSize = 48f * unit
    val half = cellSize / 2f

    for (row in -1..1) {
        for (col in -1..1) {
            val idx = (row + 1) * 3 + (col + 1)
            val cx = center.x + col * pitch
            val cy = center.y + row * pitch - 14f * unit
            val fill = when (idx) {
                activeCell -> signal
                secondaryCell -> ink
                else -> recessed
            }
            drawCircle(
                color = fill,
                radius = half,
                center = Offset(cx, cy),
            )
        }
    }
}

private fun DrawScope.drawAiAgentPreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    muted: Color,
    recessed: Color,
    signal: Color,
) {
    val outerR = 200f * unit
    drawCircle(color = recessed, radius = outerR, center = center, style = Stroke(width = 6f * unit))
    val sweep = 110f
    drawArc(
        color = signal,
        startAngle = (phase * 360f) - 90f,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(center.x - outerR, center.y - outerR),
        size = Size(outerR * 2f, outerR * 2f),
        style = Stroke(width = 8f * unit, cap = StrokeCap.Round),
    )

    val innerR = 148f * unit
    for (i in 0 until 12) {
        val rad = (i * 30.0 - 90.0) * PI / 180.0
        val pt = Offset(center.x + cos(rad).toFloat() * innerR, center.y + sin(rad).toFloat() * innerR)
        drawCircle(
            color = if (i % 3 == 0) ink else muted.copy(alpha = 0.45f),
            radius = if (i % 3 == 0) 4.5f * unit else 2.5f * unit,
            center = pt,
        )
    }
}

private fun DrawScope.drawAiBrandPreview(
    center: Offset,
    unit: Float,
    phase: Float,
    ink: Color,
    recessed: Color,
    accent: Color,
    secondary: Color,
) {
    // 3x3 animated MatrixDotLoader cluster at top quadrant + clean bottom pill
    val orbit = intArrayOf(0, 1, 2, 5, 8, 7, 6, 3)
    val head = orbit[((phase * 8f).toInt()) % 8]
    val tail = orbit[((phase * 8f).toInt() + 7) % 8]
    val pitch = 24f * unit
    val baseY = center.y - 82f * unit
    for (i in 0 until 9) {
        val r = (i / 3) - 1
        val c = (i % 3) - 1
        val col = when {
            i == head -> ink
            i == tail -> accent
            i == 4 -> secondary
            else -> recessed
        }
        drawCircle(
            color = col,
            radius = 6f * unit,
            center = Offset(center.x + c * pitch, baseY + r * pitch),
        )
    }
    drawRoundRect(
        color = recessed,
        topLeft = Offset(center.x - 76f * unit, center.y + 84f * unit),
        size = Size(152f * unit, 42f * unit),
        cornerRadius = CornerRadius(21f * unit, 21f * unit),
    )
}
