package dev.cadrin.core.design.haptic

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Tactile instrument haptic language on Android 12+ (API 31+).
 * Uses [VibrationEffect.Composition] primitives where supported, with crisp one-shot fallbacks.
 */
class CadrinHaptics(context: Context) {
    private val vibrator = runCatching {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    }.getOrNull()

    fun detentTick() = playPrimitive(
        primitiveId = VibrationEffect.Composition.PRIMITIVE_TICK,
        scale = 0.45f,
        fallbackMs = 10L,
        fallbackAmplitude = 70,
    )

    fun mechanicalClick() = playPrimitive(
        primitiveId = VibrationEffect.Composition.PRIMITIVE_CLICK,
        scale = 0.75f,
        fallbackMs = 18L,
        fallbackAmplitude = 150,
    )

    fun lockInChord() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val ignored = runCatching {
            if (v.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    VibrationEffect.Composition.PRIMITIVE_THUD,
                )
            ) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.7f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f, 45)
                    .compose()
                v.vibrate(effect)
            } else {
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 18L, 42L, 32L), intArrayOf(0, 140, 0, 220), -1))
            }
        }
    }

    fun refusalDoubleTap() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val ignored = runCatching {
            if (v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f, 65)
                    .compose()
                v.vibrate(effect)
            } else {
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 20L, 60L, 20L), intArrayOf(0, 180, 0, 180), -1))
            }
        }
    }

    private fun playPrimitive(
        primitiveId: Int,
        scale: Float,
        fallbackMs: Long,
        fallbackAmplitude: Int,
    ) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val ignored = runCatching {
            if (v.areAllPrimitivesSupported(primitiveId)) {
                v.vibrate(
                    VibrationEffect.startComposition()
                        .addPrimitive(primitiveId, scale)
                        .compose(),
                )
            } else {
                v.vibrate(VibrationEffect.createOneShot(fallbackMs, fallbackAmplitude))
            }
        }
    }
}

val LocalCadrinHaptics = staticCompositionLocalOf<CadrinHaptics?> { null }
