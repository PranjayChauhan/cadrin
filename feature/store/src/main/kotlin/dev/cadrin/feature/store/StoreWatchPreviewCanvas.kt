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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
                    distanceText = if (navState.active) navState.distanceLabel else "250 M",
                    compact = compact,
                    phase = phase,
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

                WatchPreviewKind.TURN_BY_TURN -> BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val side = minOf(maxWidth, maxHeight)
                    val density = LocalDensity.current
                    fun px(coord: Float) = side * (coord / 466f)
                    fun spPx(coord: Float) = with(density) { (side * (coord / 466f)).toSp() }

                    val instrText = if (navState.active) navState.instruction else "Turn right on\nHigh St."
                    val etaText = if (navState.active) navState.etaLabel else "9 min"
                    val remText = if (navState.active) navState.remainingDistanceLabel else "1.4 km"

                    Text(
                        text = instrText,
                        style = TextStyle(
                            fontSize = spPx(26f),
                            lineHeight = spPx(33f),
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            textAlign = TextAlign.Start,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .offset(x = px(202f), y = px(206f))
                            .width(px(212f)),
                    )

                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White)) {
                                append("$etaText \u2022 ")
                            }
                            withStyle(SpanStyle(color = Color(0xFFFF5233))) {
                                append(remText)
                            }
                        },
                        style = TextStyle(
                            fontSize = spPx(22f),
                            lineHeight = spPx(26f),
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = Modifier.offset(x = px(202f), y = px(290f)),
                    )

                    Text(
                        text = "STOP",
                        style = TextStyle(
                            fontSize = spPx(22f),
                            lineHeight = spPx(24f),
                            fontWeight = FontWeight.Medium,
                            letterSpacing = spPx(0.7f),
                            color = Color.White,
                        ),
                        maxLines = 1,
                        modifier = Modifier.offset(x = px(211f), y = px(364f)),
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

private val TURN_RIGHT_ARROW_PTS: List<Pair<Int, Int>> = listOf(
    100 to 198, 108 to 198,
    100 to 190, 108 to 190,
    100 to 182, 108 to 182,
    100 to 174, 108 to 174,
    100 to 166, 108 to 166,
    100 to 158, 108 to 158,
    101 to 150, 109 to 151,
    105 to 143, 113 to 147,
    112 to 139, 119 to 146,
    120 to 138, 127 to 146,
    128 to 138, 135 to 146,
    136 to 138, 143 to 146,
    144 to 138, 151 to 146,
    152 to 138,
    146 to 117, 153 to 124, 160 to 131, 167 to 138, 173 to 142,
    167 to 147, 160 to 154, 153 to 161, 146 to 168,
)

private val TURN_STRAIGHT_ARROW_PTS: List<Pair<Int, Int>> = listOf(
    132 to 198, 140 to 198,
    132 to 190, 140 to 190,
    132 to 182, 140 to 182,
    132 to 174, 140 to 174,
    132 to 166, 140 to 166,
    132 to 158, 140 to 158,
    132 to 150, 140 to 150,
    132 to 142, 140 to 142,
    132 to 134, 140 to 134,
    111 to 145, 118 to 138, 125 to 131, 132 to 124, 136 to 118,
    141 to 124, 148 to 131, 155 to 138, 162 to 145,
)

private val TURN_UTURN_ARROW_PTS: List<Pair<Int, Int>> = listOf(
    152 to 198, 160 to 198,
    152 to 190, 160 to 190,
    152 to 182, 160 to 182,
    152 to 174, 160 to 174,
    152 to 166, 160 to 166,
    152 to 158, 160 to 158,
    151 to 149, 158 to 147,
    146 to 141, 153 to 137,
    138 to 136, 138 to 128,
    129 to 136, 129 to 128,
    120 to 138, 117 to 130,
    113 to 146, 106 to 141,
    110 to 155, 102 to 155,
    106 to 165, 95 to 154, 117 to 154, 106 to 162,
)

private val TURN_TRAIL_GRAY_PTS: List<Pair<Int, Int>> = listOf(
    106 to 212, 109 to 221, 114 to 229, 121 to 236, 129 to 243, 136 to 250, 141 to 259,
    142 to 282, 139 to 291, 135 to 300, 130 to 309, 124 to 317, 118 to 325, 111 to 332, 104 to 339,
    133 to 272, 123 to 274, 113 to 276, 103 to 278, 93 to 280, 84 to 284,
    83 to 291, 90 to 296, 99 to 299, 108 to 303, 115 to 309, 120 to 315,
)

private fun navGlyph6x9(ch: Char): Pair<IntArray, Int> = when (ch.uppercaseChar()) {
    '0' -> intArrayOf(0b011110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110) to 6
    '1' -> intArrayOf(0b000100, 0b001100, 0b010100, 0b000100, 0b000100, 0b000100, 0b000100, 0b000100, 0b011110) to 6
    '2' -> intArrayOf(0b011110, 0b100001, 0b000001, 0b000001, 0b000110, 0b001000, 0b010000, 0b100000, 0b111111) to 6
    '3' -> intArrayOf(0b011110, 0b100001, 0b000001, 0b000001, 0b001110, 0b000001, 0b000001, 0b100001, 0b011110) to 6
    '4' -> intArrayOf(0b000010, 0b000110, 0b001010, 0b010010, 0b100010, 0b111111, 0b000010, 0b000010, 0b000010) to 6
    '5' -> intArrayOf(0b111111, 0b100000, 0b100000, 0b111110, 0b000001, 0b000001, 0b000001, 0b100001, 0b011110) to 6
    '6' -> intArrayOf(0b001110, 0b010000, 0b100000, 0b111110, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110) to 6
    '7' -> intArrayOf(0b111111, 0b000001, 0b000010, 0b000100, 0b001000, 0b010000, 0b010000, 0b010000, 0b010000) to 6
    '8' -> intArrayOf(0b011110, 0b100001, 0b100001, 0b100001, 0b011110, 0b100001, 0b100001, 0b100001, 0b011110) to 6
    '9' -> intArrayOf(0b011110, 0b100001, 0b100001, 0b100001, 0b011111, 0b000001, 0b000010, 0b000100, 0b011100) to 6
    'M' -> intArrayOf(0b100001, 0b110011, 0b101101, 0b101101, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001) to 6
    'K' -> intArrayOf(0b100001, 0b100010, 0b100100, 0b101000, 0b110000, 0b101000, 0b100100, 0b100010, 0b100001) to 6
    'F' -> intArrayOf(0b111111, 0b100000, 0b100000, 0b100000, 0b111110, 0b100000, 0b100000, 0b100000, 0b100000) to 6
    'T' -> intArrayOf(0b111111, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100) to 6
    'I' -> intArrayOf(0b011110, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b011110) to 6
    'N' -> intArrayOf(0b100001, 0b110001, 0b101001, 0b101001, 0b100101, 0b100101, 0b100011, 0b100001, 0b100001) to 6
    'O' -> intArrayOf(0b011110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110) to 6
    'W' -> intArrayOf(0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b101101, 0b101101, 0b110011, 0b100001) to 6
    'Y' -> intArrayOf(0b100001, 0b100001, 0b010010, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100) to 6
    'D' -> intArrayOf(0b111110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b111110) to 6
    '.' -> intArrayOf(0, 0, 0, 0, 0, 0, 0, 0b011000, 0b011000) to 3
    '-' -> intArrayOf(0, 0, 0, 0, 0b011110, 0, 0, 0, 0) to 5
    else -> intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0) to 3
}

private fun DrawScope.drawTurnByTurnPreview(
    center: Offset,
    unit: Float,
    maneuver: NavManeuver,
    distanceText: String,
    compact: Boolean,
    phase: Float,
) {
    fun pt(gx: Float, gy: Float) = Offset(center.x + (gx - 233f) * unit, center.y + (gy - 233f) * unit)

    val arcGlow = Color(0xFF8A1806)
    val arcCore = Color(0xFFFF4A20)
    val arcR = 207f * unit
    val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
    val arcSize = Size(arcR * 2f, arcR * 2f)

    // 1. 17 discrete round gray perimeter dots along upper-left curve (195.5..241.0 deg, zero solid gray arc)
    for (i in 0 until 17) {
        val deg = 195.5 + i * ((241.0 - 195.5) / 16.0)
        val rad = deg * PI / 180.0
        val dotCenter = Offset(
            center.x + cos(rad).toFloat() * arcR,
            center.y + sin(rad).toFloat() * arcR,
        )
        drawCircle(
            color = Color(0xFF7C7E80),
            radius = 2.6f * unit,
            center = dotCenter,
        )
    }

    // 2. Luminous 258-deg orange-red outer arc (294 deg -> 192 deg, r=207)
    drawArc(
        color = arcGlow.copy(alpha = 0.48f),
        startAngle = 294f,
        sweepAngle = 258f,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = 14f * unit, cap = StrokeCap.Round),
    )
    drawArc(
        color = arcCore,
        startAngle = 294f,
        sweepAngle = 258f,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = 6f * unit, cap = StrokeCap.Round),
    )

    // Top CMF Watch system clock ("07:10") + battery indicator inside the top bezel gap
    if (!compact) {
        val clockDigits = "07:10"
        var cx = 191f
        val cy = 36f
        val cp = 2.5f
        for (ch in clockDigits) {
            if (ch == ':') {
                drawCircle(color = Color.White, radius = 1.15f * unit, center = pt(cx + 1.5f, cy + 5f))
                drawCircle(color = Color.White, radius = 1.15f * unit, center = pt(cx + 1.5f, cy + 13f))
                cx += 6.5f
                continue
            }
            val (rows, cols) = navGlyph6x9(ch)
            for (rIdx in rows.indices) {
                val bits = rows[rIdx]
                for (cIdx in 0 until cols) {
                    if ((bits and (1 shl (5 - cIdx))) != 0) {
                        drawCircle(
                            color = Color.White,
                            radius = 1.0f * unit,
                            center = pt(cx + cIdx * cp, cy + rIdx * 2.2f),
                        )
                    }
                }
            }
            cx += cols * cp + 3.2f
        }
        drawRoundRect(
            color = Color(0xFF8C8E94),
            topLeft = pt(274f, 34f),
            size = Size(4f * unit, 2f * unit),
            cornerRadius = CornerRadius(1f * unit, 1f * unit),
        )
        drawRoundRect(
            color = Color(0xFF8C8E94),
            topLeft = pt(270f, 36f),
            size = Size(12f * unit, 19f * unit),
            cornerRadius = CornerRadius(2.5f * unit, 2.5f * unit),
            style = Stroke(width = 1.6f * unit),
        )
        drawRoundRect(
            color = Color(0xFF8C8E94).copy(alpha = 0.65f),
            topLeft = pt(272.5f, 41f),
            size = Size(7f * unit, 11.5f * unit),
            cornerRadius = CornerRadius(1.2f * unit, 1.2f * unit),
        )
    }

    // 3. Exact 2-column glowing orange-red turn arrow with hollow '>' chevron head
    val arrowHalo = Color(0xFFE83812)
    val arrowCore = Color(0xFFFF9854)
    val isLeft = maneuver == NavManeuver.LEFT || maneuver == NavManeuver.SLIGHT_LEFT
    val arrowPts = when (maneuver) {
        NavManeuver.STRAIGHT -> TURN_STRAIGHT_ARROW_PTS
        NavManeuver.UTURN, NavManeuver.ROUNDABOUT -> TURN_UTURN_ARROW_PTS
        else -> TURN_RIGHT_ARROW_PTS
    }
    for ((rawX, rawY) in arrowPts) {
        val gx = if (isLeft) (272 - rawX).toFloat() else rawX.toFloat()
        val p = pt(gx, rawY.toFloat())
        drawCircle(color = arrowHalo.copy(alpha = 0.36f), radius = 5.2f * unit, center = p)
        drawCircle(color = arrowCore, radius = 2.35f * unit, center = p)
    }

    // 4. Exact 27-dot winding hairpin route trail + glowing live orange-red location node
    val pulse = 0.78f + 0.22f * sin(phase * 2f * PI).toFloat()
    for ((tx, ty) in TURN_TRAIL_GRAY_PTS) {
        val gx = if (isLeft) (256 - tx).toFloat() else tx.toFloat()
        drawCircle(
            color = Color(0xFF989CA4),
            radius = 1.85f * unit,
            center = pt(gx, ty.toFloat()),
        )
    }
    val nodePos = pt(if (isLeft) (256 - 144).toFloat() else 144f, 271f)
    drawCircle(color = Color(0xFFFF4818).copy(alpha = 0.44f * pulse), radius = 8.8f * unit, center = nodePos)
    drawCircle(color = Color(0xFFFF6830), radius = 4.6f * unit, center = nodePos)
    drawCircle(color = Color(0xFFFFD096), radius = 2.6f * unit, center = nodePos)

    // 5. Plump 6x9 glowing white dot-matrix hero distance ("250 M", open oval '0' without slash)
    val nonSpaceCount = distanceText.count { it != ' ' }
    val pitch = if (nonSpaceCount <= 4) 6f else 5f
    val y0 = if (nonSpaceCount <= 4) 142f else 146f
    val dotCoreR = (if (nonSpaceCount <= 4) 2.25f else 1.95f) * unit
    val dotGlowR = (if (nonSpaceCount <= 4) 3.8f else 3.2f) * unit
    var gxCursor = 204f
    for (ch in distanceText.take(7)) {
        if (ch == ' ') {
            gxCursor += if (pitch == 6f) 16f else 11f
            continue
        }
        val (rows, cols) = navGlyph6x9(ch)
        for (rIdx in rows.indices) {
            val bits = rows[rIdx]
            for (cIdx in 0 until cols) {
                if ((bits and (1 shl (5 - cIdx))) != 0) {
                    val dp = pt(gxCursor + cIdx * pitch, y0 + rIdx * pitch)
                    drawCircle(color = Color(0xFFB8BCC4).copy(alpha = 0.34f), radius = dotGlowR, center = dp)
                    drawCircle(color = Color.White, radius = dotCoreR, center = dp)
                }
            }
        }
        gxCursor += cols * pitch + pitch
        if (gxCursor + 4f * pitch >= 398f) break
    }

    // 6. Bottom red "■ STOP" stadium pill (x=147..323, y=348..408)
    drawRoundRect(
        color = Color(0xFFD2241C),
        topLeft = pt(147f, 348f),
        size = Size(176f * unit, 60f * unit),
        cornerRadius = CornerRadius(30f * unit, 30f * unit),
    )
    drawRoundRect(
        color = Color.White,
        topLeft = pt(186f, 371f),
        size = Size(14f * unit, 14f * unit),
        cornerRadius = CornerRadius(2.2f * unit, 2.2f * unit),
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
