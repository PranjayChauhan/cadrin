package dev.cadrin.core.design.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import dev.cadrin.core.design.haptic.CadrinHaptics
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.token.CadrinColorTokens
import dev.cadrin.core.design.token.CadrinMotionTokens
import dev.cadrin.core.design.token.CadrinShapeTokens
import dev.cadrin.core.design.token.CadrinSpacingTokens
import dev.cadrin.core.design.token.CadrinTypographyTokens
import dev.cadrin.core.design.token.DarkCadrinColors
import dev.cadrin.core.design.token.LightCadrinColors

enum class CadrinThemeMode(val label: String) {
    DARK("DARK"),
    LIGHT("LIGHT"),
    SYSTEM("AUTO");

    companion object {
        fun fromStored(value: String?): CadrinThemeMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DARK
    }
}

private val LocalCadrinColors = staticCompositionLocalOf { DarkCadrinColors }
private val LocalCadrinSpacing = staticCompositionLocalOf { CadrinSpacingTokens() }
private val LocalCadrinShapes = staticCompositionLocalOf { CadrinShapeTokens() }
private val LocalCadrinTypography = staticCompositionLocalOf { CadrinTypographyTokens() }
private val LocalCadrinMotion = staticCompositionLocalOf { CadrinMotionTokens() }
private val LocalCadrinIsDark = staticCompositionLocalOf { true }

object CadrinTheme {
    val colors: CadrinColorTokens
        @Composable @ReadOnlyComposable get() = LocalCadrinColors.current

    val spacing: CadrinSpacingTokens
        @Composable @ReadOnlyComposable get() = LocalCadrinSpacing.current

    val shapes: CadrinShapeTokens
        @Composable @ReadOnlyComposable get() = LocalCadrinShapes.current

    val typography: CadrinTypographyTokens
        @Composable @ReadOnlyComposable get() = LocalCadrinTypography.current

    val motion: CadrinMotionTokens
        @Composable @ReadOnlyComposable get() = LocalCadrinMotion.current

    val isDark: Boolean
        @Composable @ReadOnlyComposable get() = LocalCadrinIsDark.current
}

@Composable
fun CadrinTheme(
    themeMode: CadrinThemeMode = CadrinThemeMode.DARK,
    dynamicColorOptIn: Boolean = false,
    forceReducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        CadrinThemeMode.DARK -> true
        CadrinThemeMode.LIGHT -> false
        CadrinThemeMode.SYSTEM -> systemDark
    }

    val systemAnimScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    }

    val baseColors = if (isDark) DarkCadrinColors else LightCadrinColors
    val colors = remember(isDark, dynamicColorOptIn, context) {
        if (dynamicColorOptIn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dynamic = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            // Guarded Material You: subtly tint neutral enclosures without washing out Signal Red or inks
            val tintWeight = if (isDark) 0.16f else 0.18f
            baseColors.copy(
                canvas = lerp(baseColors.canvas, dynamic.background, tintWeight * 0.7f),
                panel = lerp(baseColors.panel, dynamic.surface, tintWeight),
                recessed = lerp(baseColors.recessed, dynamic.surfaceVariant, tintWeight),
                elevated = lerp(baseColors.elevated, dynamic.surfaceVariant, tintWeight * 1.15f),
                borderHairline = lerp(baseColors.borderHairline, dynamic.outlineVariant, tintWeight),
            )
        } else {
            baseColors
        }
    }

    val typography = remember { CadrinTypographyTokens() }
    val spacing = remember { CadrinSpacingTokens() }
    val shapes = remember { CadrinShapeTokens() }
    val motion = remember(forceReducedMotion, systemAnimScale) {
        CadrinMotionTokens(reducedMotion = forceReducedMotion || systemAnimScale == 0f)
    }
    val haptics = remember(context) { CadrinHaptics(context) }

    val materialColors = if (isDark) {
        darkColorScheme(
            primary = colors.signalPrimary,
            onPrimary = colors.signalOnPrimary,
            background = colors.canvas,
            onBackground = colors.inkPrimary,
            surface = colors.panel,
            onSurface = colors.inkPrimary,
            surfaceVariant = colors.recessed,
            onSurfaceVariant = colors.inkSecondary,
            outline = colors.borderHairline,
            error = colors.statusError,
        )
    } else {
        lightColorScheme(
            primary = colors.signalPrimary,
            onPrimary = colors.signalOnPrimary,
            background = colors.canvas,
            onBackground = colors.inkPrimary,
            surface = colors.panel,
            onSurface = colors.inkPrimary,
            surfaceVariant = colors.recessed,
            onSurfaceVariant = colors.inkSecondary,
            outline = colors.borderHairline,
            error = colors.statusError,
        )
    }

    val materialTypography = Typography(
        displayLarge = typography.displayHero,
        headlineMedium = typography.displaySection,
        titleMedium = typography.titleCard,
        bodyLarge = typography.bodyDefault,
        bodyMedium = typography.bodyCompact,
        labelMedium = typography.labelEngraved,
    )

    CompositionLocalProvider(
        LocalCadrinColors provides colors,
        LocalCadrinSpacing provides spacing,
        LocalCadrinShapes provides shapes,
        LocalCadrinTypography provides typography,
        LocalCadrinMotion provides motion,
        LocalCadrinHaptics provides haptics,
        LocalCadrinIsDark provides isDark,
    ) {
        MaterialTheme(
            colorScheme = materialColors,
            typography = materialTypography,
            content = content,
        )
    }
}
