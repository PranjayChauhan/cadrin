package dev.cadrin.feature.mirror

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import dev.cadrin.core.design.component.DotMatrixCanvas
import dev.cadrin.core.design.component.DotMatrixPattern
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.MirrorPreset
import dev.cadrin.core.model.WatchInputEvent
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.model.WatchStorageBreakdown
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Pixel-accurate 466x466 circular watch face preview rendered inside
 * [dev.cadrin.core.design.component.WatchBezelStage]. Reflects live wall-clock time,
 * BLE link status, and real installed watch slots when connected.
 */
@Composable
fun WatchDisplayRenderer(
    preset: MirrorPreset,
    showPixelGrid: Boolean,
    connectionState: ConnectionState,
    storageBreakdown: WatchStorageBreakdown,
    onWatchInput: (WatchInputEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    val connected = connectionState as? ConnectionState.Connected
    val isConnected = connected != null
    var tapStep by remember { mutableIntStateOf(0) }

    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowEpochMs = System.currentTimeMillis()
            val toNextSecond = 1_000L - (nowEpochMs % 1_000L)
            delay(toNextSecond.coerceIn(100L, 1_000L))
        }
    }

    val zonedNow = remember(nowEpochMs) {
        Instant.ofEpochMilli(nowEpochMs).atZone(ZoneId.systemDefault())
    }
    val hhMm = remember(zonedNow.minute, zonedNow.hour) {
        zonedNow.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
    }
    val dateTag = remember(zonedNow.dayOfYear) {
        zonedNow.format(DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)).uppercase(Locale.US)
    }
    val shortDateTag = remember(zonedNow.dayOfYear) {
        zonedNow.format(DateTimeFormatter.ofPattern("EEE dd", Locale.US)).uppercase(Locale.US)
    }
    val second = zonedNow.second
    val minute = zonedNow.minute
    val hour12 = zonedNow.hour % 12

    val openCodeSlot = remember(storageBreakdown.appBreakdowns) {
        storageBreakdown.appBreakdowns.firstOrNull {
            it.packageName.equals("OpenCode", ignoreCase = true)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    tapStep += 1
                    haptics?.detentTick()
                    onWatchInput(WatchInputEvent.Tap(nx, ny))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Base 466px circular watch face canvas (ticks, rings, hands, pixel grid)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val unit = minOf(size.width, size.height) / 466f
            val center = Offset(size.width / 2f, size.height / 2f)

            when (preset) {
                MirrorPreset.DOT_DIAL -> drawDotDialBackdrop(
                    center = center,
                    unit = unit,
                    second = second,
                    storageFraction = storageBreakdown.usedFraction,
                    inkPrimary = colors.bezelScreenInk,
                    inkTertiary = colors.bezelScreenInkTertiary,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                    statusOk = colors.statusOk,
                    isConnected = isConnected,
                )

                MirrorPreset.CHRONO -> drawInstrumentChrono(
                    center = center,
                    unit = unit,
                    hour12 = hour12,
                    minute = minute,
                    second = second,
                    inkPrimary = colors.bezelScreenInk,
                    inkSecondary = colors.bezelScreenInkSecondary,
                    inkTertiary = colors.bezelScreenInkTertiary,
                    signal = colors.bezelScreenSignal,
                )

                MirrorPreset.NAV -> drawNavigationBackdrop(
                    center = center,
                    unit = unit,
                    stepIndex = tapStep,
                    inkPrimary = colors.bezelScreenInk,
                    recessed = colors.bezelScreenRecessed,
                    signal = colors.bezelScreenSignal,
                )

                MirrorPreset.AI_STREAM -> drawAiBackdrop(
                    center = center,
                    unit = unit,
                    second = second,
                    borderHairline = colors.bezelScreenRecessed,
                    signal = if (openCodeSlot != null) colors.statusOk else colors.bezelScreenSignal,
                )
            }

            if (showPixelGrid) {
                draw466SafeZoneOverlay(
                    center = center,
                    unit = unit,
                    signal = colors.bezelScreenSignal,
                    hairline = colors.bezelScreenInkTertiary,
                )
            }
        }

        // Foreground watch-face typography inside the 466px OLED safe circle
        when (preset) {
            MirrorPreset.DOT_DIAL -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                modifier = Modifier.padding(spacing.md),
            ) {
                Text(
                    text = dateTag,
                    style = typography.labelEngraved,
                    color = colors.bezelScreenInkSecondary,
                )
                Text(
                    text = hhMm,
                    style = typography.displayHero,
                    color = colors.bezelScreenInk,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isConnected) {
                            "${storageBreakdown.usedSlots}/${storageBreakdown.totalSlots} APPS"
                        } else {
                            "STANDBY"
                        },
                        style = typography.labelEngraved,
                        color = if (isConnected) colors.statusOk else colors.bezelScreenInkTertiary,
                    )
                    Text(
                        text = "·",
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkTertiary,
                    )
                    Text(
                        text = if (isConnected) {
                            WatchStorageAnalyzer.formatBytes(storageBreakdown.freeBytes)
                        } else {
                            "60HZ"
                        },
                        style = typography.labelEngraved,
                        color = colors.bezelScreenInkSecondary,
                    )
                }
            }

            MirrorPreset.CHRONO -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = spacing.xl),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = shortDateTag,
                    style = typography.labelEngraved,
                    color = colors.bezelScreenInkSecondary,
                )
                Text(
                    text = if (isConnected) {
                        connected.loader?.let { "STUB v${it.stubVersion}" } ?: "BLE OK"
                    } else {
                        String.format(Locale.US, "%02d:%02d", zonedNow.hour, minute)
                    },
                    style = typography.labelEngraved,
                    color = if (isConnected) colors.statusOk else colors.bezelScreenInkSecondary,
                )
            }

            MirrorPreset.NAV -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                modifier = Modifier.padding(spacing.lg),
            ) {
                val steps = listOf(
                    Triple("240 M", "TURN RIGHT", "MAIN ST"),
                    Triple("650 M", "KEEP LEFT", "PARK AVE"),
                    Triple("1.2 KM", "ARRIVE", "DESTINATION"),
                )
                val active = steps[Math.floorMod(tapStep, steps.size)]
                Text(
                    text = active.second,
                    style = typography.labelEngraved,
                    color = colors.bezelScreenSignal,
                )
                Text(
                    text = active.first,
                    style = typography.displaySection,
                    color = colors.bezelScreenInk,
                )
                Text(
                    text = active.third,
                    style = typography.labelEngraved,
                    color = colors.bezelScreenInkSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            MirrorPreset.AI_STREAM -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.padding(spacing.lg),
            ) {
                DotMatrixCanvas(
                    pattern = if (openCodeSlot != null) DotMatrixPattern.CONNECTED else DotMatrixPattern.THINKING,
                    gridSize = 5,
                    size = spacing.xl,
                    activeColor = colors.bezelScreenInk,
                    accentColor = if (openCodeSlot != null) colors.statusOk else colors.bezelScreenSignal,
                    inactiveColor = colors.bezelScreenRecessed,
                )
                Text(
                    text = "OPENCODE",
                    style = typography.labelEngraved,
                    color = if (openCodeSlot != null) colors.statusOk else colors.bezelScreenSignal,
                )
                Text(
                    text = when {
                        !isConnected -> "OFFLINE\nLINK WATCH"
                        openCodeSlot != null -> String.format(
                            Locale.US,
                            "SLOT %02d READY\n%s",
                            openCodeSlot.slot,
                            hhMm,
                        )
                        else -> "NOT INSTALLED\nGET IN STORE"
                    },
                    style = typography.labelEngraved,
                    color = colors.bezelScreenInk,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun DrawScope.drawDotDialBackdrop(
    center: Offset,
    unit: Float,
    second: Int,
    storageFraction: Float,
    inkPrimary: Color,
    inkTertiary: Color,
    recessed: Color,
    signal: Color,
    statusOk: Color,
    isConnected: Boolean,
) {
    val rimRadius = 204f * unit
    val activeIdx = second / 5

    for (i in 0 until 60) {
        val angleRad = (i * 6.0 - 90.0) * PI / 180.0
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val isHour = i % 5 == 0
        val dotCenter = Offset(center.x + cosA * rimRadius, center.y + sinA * rimRadius)
        when {
            i == second -> drawCircle(color = signal, radius = 6.5f * unit, center = dotCenter)
            isHour && (i / 5) == activeIdx -> drawCircle(color = inkPrimary, radius = 4.8f * unit, center = dotCenter)
            isHour -> drawCircle(color = inkTertiary, radius = 3.5f * unit, center = dotCenter)
            else -> drawCircle(color = inkTertiary.copy(alpha = 0.45f), radius = 1.6f * unit, center = dotCenter)
        }
    }

    // Top 12 o'clock BLE link indicator arc
    val arcRadius = 178f * unit
    drawArc(
        color = if (isConnected) statusOk.copy(alpha = 0.8f) else inkTertiary.copy(alpha = 0.35f),
        startAngle = -112f,
        sweepAngle = 44f,
        useCenter = false,
        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
        size = Size(arcRadius * 2f, arcRadius * 2f),
        style = Stroke(width = 4.5f * unit, cap = StrokeCap.Round),
    )

    // Bottom 6 o'clock flash storage gauge arc
    drawArc(
        color = recessed,
        startAngle = 68f,
        sweepAngle = 44f,
        useCenter = false,
        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
        size = Size(arcRadius * 2f, arcRadius * 2f),
        style = Stroke(width = 4.5f * unit, cap = StrokeCap.Round),
    )
    drawArc(
        color = if (isConnected) inkPrimary.copy(alpha = 0.75f) else inkTertiary.copy(alpha = 0.35f),
        startAngle = 68f,
        sweepAngle = 44f * storageFraction.coerceIn(0.05f, 1f),
        useCenter = false,
        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
        size = Size(arcRadius * 2f, arcRadius * 2f),
        style = Stroke(width = 4.5f * unit, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawInstrumentChrono(
    center: Offset,
    unit: Float,
    hour12: Int,
    minute: Int,
    second: Int,
    inkPrimary: Color,
    inkSecondary: Color,
    inkTertiary: Color,
    signal: Color,
) {
    val outer = 212f * unit
    for (i in 0 until 60) {
        val angleRad = (i * 6.0 - 90.0) * PI / 180.0
        val isMajor = i % 5 == 0
        val inner = if (isMajor) 186f * unit else 198f * unit
        drawLine(
            color = when {
                i == 0 -> signal
                isMajor -> inkPrimary
                else -> inkTertiary
            },
            start = Offset(center.x + cos(angleRad).toFloat() * inner, center.y + sin(angleRad).toFloat() * inner),
            end = Offset(center.x + cos(angleRad).toFloat() * outer, center.y + sin(angleRad).toFloat() * outer),
            strokeWidth = if (isMajor) 4f * unit else 1.8f * unit,
        )
    }

    val hourAngle = ((hour12 + minute / 60.0) * 30.0 - 90.0) * PI / 180.0
    val minAngle = ((minute + second / 60.0) * 6.0 - 90.0) * PI / 180.0
    val secAngle = (second * 6.0 - 90.0) * PI / 180.0

    drawLine(
        color = inkPrimary,
        start = center,
        end = Offset(center.x + cos(hourAngle).toFloat() * 112f * unit, center.y + sin(hourAngle).toFloat() * 112f * unit),
        strokeWidth = 9f * unit,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = inkSecondary,
        start = center,
        end = Offset(center.x + cos(minAngle).toFloat() * 162f * unit, center.y + sin(minAngle).toFloat() * 162f * unit),
        strokeWidth = 6f * unit,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = signal,
        start = Offset(center.x - cos(secAngle).toFloat() * 28f * unit, center.y - sin(secAngle).toFloat() * 28f * unit),
        end = Offset(center.x + cos(secAngle).toFloat() * 178f * unit, center.y + sin(secAngle).toFloat() * 178f * unit),
        strokeWidth = 3.2f * unit,
        cap = StrokeCap.Round,
    )
    drawCircle(color = signal, radius = 8f * unit, center = center)
}

private fun DrawScope.drawNavigationBackdrop(
    center: Offset,
    unit: Float,
    stepIndex: Int,
    inkPrimary: Color,
    recessed: Color,
    signal: Color,
) {
    val ringR = 198f * unit
    drawCircle(
        color = recessed,
        radius = ringR,
        center = center,
        style = Stroke(width = 12f * unit),
    )
    val sweep = 110f + (Math.floorMod(stepIndex, 3) * 95f)
    drawArc(
        color = signal,
        startAngle = -90f,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(center.x - ringR, center.y - ringR),
        size = Size(ringR * 2f, ringR * 2f),
        style = Stroke(width = 12f * unit, cap = StrokeCap.Butt),
    )

    // Minimalist directional chevron above center
    val yTop = center.y - 122f * unit
    drawLine(
        color = inkPrimary,
        start = Offset(center.x - 24f * unit, yTop + 18f * unit),
        end = Offset(center.x, yTop - 6f * unit),
        strokeWidth = 7f * unit,
        cap = StrokeCap.Square,
    )
    drawLine(
        color = inkPrimary,
        start = Offset(center.x, yTop - 6f * unit),
        end = Offset(center.x + 24f * unit, yTop + 18f * unit),
        strokeWidth = 7f * unit,
        cap = StrokeCap.Square,
    )
}

private fun DrawScope.drawAiBackdrop(
    center: Offset,
    unit: Float,
    second: Int,
    borderHairline: Color,
    signal: Color,
) {
    val r = 196f * unit
    drawCircle(
        color = borderHairline,
        radius = r,
        center = center,
        style = Stroke(width = 3f * unit),
    )
    val sweepStart = -90f + (second * 6f)
    drawArc(
        color = signal,
        startAngle = sweepStart,
        sweepAngle = 54f,
        useCenter = false,
        topLeft = Offset(center.x - r, center.y - r),
        size = Size(r * 2f, r * 2f),
        style = Stroke(width = 6f * unit, cap = StrokeCap.Butt),
    )
}

private fun DrawScope.draw466SafeZoneOverlay(
    center: Offset,
    unit: Float,
    signal: Color,
    hairline: Color,
) {
    drawCircle(
        color = signal.copy(alpha = 0.55f),
        radius = 200f * unit,
        center = center,
        style = Stroke(width = 1.5f * unit),
    )
    drawLine(
        color = hairline.copy(alpha = 0.5f),
        start = Offset(center.x, 0f),
        end = Offset(center.x, size.height),
        strokeWidth = 1f * unit,
    )
    drawLine(
        color = hairline.copy(alpha = 0.5f),
        start = Offset(0f, center.y),
        end = Offset(size.width, center.y),
        strokeWidth = 1f * unit,
    )
}
