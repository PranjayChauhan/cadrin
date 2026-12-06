package dev.cadrin.core.design.token

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadrin.core.design.R

/**
 * Single source of truth for all visual, spatial, and motion tokens in Cadrin.
 * Feature modules MUST reference these tokens via [dev.cadrin.core.design.theme.CadrinTheme]
 * and never declare raw colors, dimensions, or animation durations.
 */
@Immutable
data class CadrinColorTokens(
    val canvas: Color,
    val panel: Color,
    val recessed: Color,
    val elevated: Color,
    val borderHairline: Color,
    val borderActive: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val signalPrimary: Color,
    val signalOnPrimary: Color,
    val statusOk: Color,
    val statusWarn: Color,
    val statusError: Color,
    val bezelOuter: Color,
    val bezelInner: Color,
    val bezelCrown: Color,
    val bezelScreenCanvas: Color,
    val bezelScreenInk: Color,
    val bezelScreenInkSecondary: Color,
    val bezelScreenInkTertiary: Color,
    val bezelScreenRecessed: Color,
    val bezelScreenSignal: Color,
)

val DarkCadrinColors = CadrinColorTokens(
    canvas = Color(0xFF0B0B0D),
    panel = Color(0xFF131315),
    recessed = Color(0xFF1A1A1E),
    elevated = Color(0xFF232329),
    borderHairline = Color(0xFF232328),
    borderActive = Color(0xFF3E3E46),
    inkPrimary = Color(0xFFF4F4F5),
    inkSecondary = Color(0xFF8E8E98),
    inkTertiary = Color(0xFF5A5A64),
    signalPrimary = Color(0xFFEF4444),
    signalOnPrimary = Color(0xFFFFFFFF),
    statusOk = Color(0xFF34D399),
    statusWarn = Color(0xFFF59E0B),
    statusError = Color(0xFFEF4444),
    bezelOuter = Color(0xFF242428),
    bezelInner = Color(0xFF08080A),
    bezelCrown = Color(0xFF3A3A40),
    bezelScreenCanvas = Color(0xFF000000),
    bezelScreenInk = Color(0xFFF4F4F5),
    bezelScreenInkSecondary = Color(0xFF8E8E98),
    bezelScreenInkTertiary = Color(0xFF52525B),
    bezelScreenRecessed = Color(0xFF18181C),
    bezelScreenSignal = Color(0xFFEF4444),
)

/**
 * Braun / Teenage Engineering Field-inspired warm anodized light palette.
 * Physical watch bezel and AMOLED screen stay true hardware black for realism.
 */
val LightCadrinColors = CadrinColorTokens(
    canvas = Color(0xFFF5F4F0),
    panel = Color(0xFFFFFFFF),
    recessed = Color(0xFFECEAE3),
    elevated = Color(0xFFE1DFD7),
    borderHairline = Color(0xFFDDDAD1),
    borderActive = Color(0xFFA6A39A),
    inkPrimary = Color(0xFF111114),
    inkSecondary = Color(0xFF5A5A64),
    inkTertiary = Color(0xFF8C8C96),
    signalPrimary = Color(0xFFDC2626),
    signalOnPrimary = Color(0xFFFFFFFF),
    statusOk = Color(0xFF16A34A),
    statusWarn = Color(0xFFD97706),
    statusError = Color(0xFFDC2626),
    bezelOuter = Color(0xFF28282C),
    bezelInner = Color(0xFF0A0A0B),
    bezelCrown = Color(0xFF44444B),
    bezelScreenCanvas = Color(0xFF050505),
    bezelScreenInk = Color(0xFFF4F4F5),
    bezelScreenInkSecondary = Color(0xFF96969E),
    bezelScreenInkTertiary = Color(0xFF52525A),
    bezelScreenRecessed = Color(0xFF1A1A1E),
    bezelScreenSignal = Color(0xFFEF4444),
)

@Immutable
data class CadrinSpacingTokens(
    val xxs: Dp = 4.dp,
    val xs: Dp = 8.dp,
    val sm: Dp = 12.dp,
    val md: Dp = 16.dp,
    val lg: Dp = 24.dp,
    val xl: Dp = 32.dp,
    val xxl: Dp = 48.dp,
    val hairline: Dp = 1.dp,
    val minTouchTarget: Dp = 48.dp,
    val bezelHeroSize: Dp = 228.dp,
    val bezelMirrorSize: Dp = 264.dp,
    val bezelCompactSize: Dp = 124.dp,
    val bezelStoreHeroSize: Dp = 168.dp,
    val bezelStoreThumbSize: Dp = 84.dp,
    val bezelDetailSize: Dp = 220.dp,
    val crownScrubberWidth: Dp = 44.dp,
    val crownScrubberHeight: Dp = 172.dp,
    val chipHeight: Dp = 36.dp,
    val dotCellSmall: Dp = 4.dp,
    val dotCellMedium: Dp = 6.dp,
    val buttonHeight: Dp = 54.dp,
    val inputMinHeight: Dp = 48.dp,
    val iconSize: Dp = 22.dp,
    val iconSmall: Dp = 18.dp,
    val barHeight: Dp = 68.dp,
)

@Immutable
data class CadrinShapeTokens(
    val micro: Shape = RoundedCornerShape(6.dp),
    val control: Shape = RoundedCornerShape(12.dp),
    val module: Shape = RoundedCornerShape(20.dp),
    val pill: Shape = CircleShape,
)

@Immutable
data class CadrinMotionTokens(
    val reducedMotion: Boolean = false,
    val snapDurationMs: Int = 140,
    val panelDurationMs: Int = 280,
    val staggerStepMs: Int = 32,
    val staggerCapMs: Int = 160,
    val pulsePeriodMs: Int = 1400,
    val streamCharIntervalMs: Long = 16L,
    val pressScale: Float = 0.97f,
) {
    fun <T> snapSpring(): SpringSpec<T> = if (reducedMotion) {
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
    } else {
        spring(dampingRatio = 0.82f, stiffness = 900f)
    }

    fun <T> panelSpring(): SpringSpec<T> = if (reducedMotion) {
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
    } else {
        spring(dampingRatio = 0.85f, stiffness = 420f)
    }

    fun <T> settleSpring(): SpringSpec<T> = if (reducedMotion) {
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
    } else {
        spring(dampingRatio = 0.72f, stiffness = 240f)
    }
}

private val GoogleFontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private fun downloadableFamily(name: String, fallback: FontFamily): FontFamily = runCatching {
    val font = GoogleFont(name)
    FontFamily(
        Font(googleFont = font, fontProvider = GoogleFontProvider, weight = FontWeight.Normal),
        Font(googleFont = font, fontProvider = GoogleFontProvider, weight = FontWeight.Medium),
        Font(googleFont = font, fontProvider = GoogleFontProvider, weight = FontWeight.SemiBold),
        Font(googleFont = font, fontProvider = GoogleFontProvider, weight = FontWeight.Bold),
    )
}.getOrDefault(fallback)

object CadrinFonts {
    val DisplayDot: FontFamily by lazy { downloadableFamily("Doto", FontFamily.Monospace) }
    val Heading: FontFamily by lazy { downloadableFamily("Space Grotesk", FontFamily.SansSerif) }
    val Body: FontFamily by lazy { downloadableFamily("Inter", FontFamily.SansSerif) }
    val Mono: FontFamily by lazy { downloadableFamily("JetBrains Mono", FontFamily.Monospace) }
}

@Immutable
data class CadrinTypographyTokens(
    val displayHero: TextStyle = TextStyle(
        fontFamily = CadrinFonts.DisplayDot,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.02.sp,
        fontFeatureSettings = "tnum",
    ),
    val displaySection: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Heading,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.4).sp,
    ),
    val titleCard: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Heading,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.2).sp,
    ),
    val bodyDefault: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Body,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    val bodyCompact: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Body,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
    ),
    val labelEngraved: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Mono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum",
    ),
    val metricTabular: TextStyle = TextStyle(
        fontFamily = CadrinFonts.Mono,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    ),
)
