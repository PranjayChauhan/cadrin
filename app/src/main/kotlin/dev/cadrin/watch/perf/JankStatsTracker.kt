package dev.cadrin.watch.perf

import android.view.Window
import androidx.metrics.performance.JankStats
import dev.cadrin.core.model.JankSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Attaches AndroidX [JankStats] to the active window to continuously verify Cadrin's
 * 60/120 fps zero-jank performance budget at runtime.
 */
class JankStatsTracker(window: Window) {
    private val _snapshot = MutableStateFlow(JankSnapshot())
    val snapshot: StateFlow<JankSnapshot> = _snapshot.asStateFlow()

    private val jankStats: JankStats = JankStats.createAndTrack(window) { frameData ->
        val durationMs = frameData.frameDurationUiNanos / 1_000_000.0
        _snapshot.update { prev ->
            prev.copy(
                totalFrames = prev.totalFrames + 1L,
                jankyFrames = prev.jankyFrames + if (frameData.isJank) 1L else 0L,
                worstFrameMs = maxOf(prev.worstFrameMs, durationMs),
            )
        }
    }

    fun setTrackingEnabled(enabled: Boolean) {
        jankStats.isTrackingEnabled = enabled
    }
}
