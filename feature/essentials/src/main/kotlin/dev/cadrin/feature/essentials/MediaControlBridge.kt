package dev.cadrin.feature.essentials

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cadrin.core.model.MediaDeckState
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Zero-permission Android system media deck controller using [AudioManager].
 * Dispatches real hardware media key events and reads/adjusts STREAM_MUSIC volume.
 */
@Singleton
class MediaControlBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val audioManager: AudioManager?
        get() = context.getSystemService(AudioManager::class.java)

    fun readCurrentState(previous: MediaDeckState = MediaDeckState()): MediaDeckState {
        val am = audioManager ?: return previous
        val isPlaying = runCatching { am.isMusicActive }.getOrDefault(previous.isPlaying)
        val volumePct = readVolumePercent(am)
        return previous.copy(
            isPlaying = isPlaying,
            volumePercent = volumePct,
            artist = if (isPlaying) "Active Android audio output" else "Paused · Ready for transport",
        )
    }

    fun togglePlayPause(): MediaDeckState {
        dispatchKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val am = audioManager
        val playingNow = !(runCatching { am?.isMusicActive }.getOrDefault(false) ?: false)
        return MediaDeckState(
            title = "System Audio",
            artist = if (playingNow) "Playing on phone output" else "Paused via Cadrin Deck",
            isPlaying = playingNow,
            volumePercent = am?.let { readVolumePercent(it) } ?: 50,
        )
    }

    fun nextTrack(): MediaDeckState {
        dispatchKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        return readCurrentState().copy(artist = "Skipped to next track")
    }

    fun previousTrack(): MediaDeckState {
        dispatchKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        return readCurrentState().copy(artist = "Returned to previous track")
    }

    fun adjustVolume(increase: Boolean): MediaDeckState {
        val am = audioManager ?: return MediaDeckState()
        runCatching {
            val direction = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        }
        return readCurrentState()
    }

    fun encodeWatchFrame(state: MediaDeckState): ByteArray {
        val playFlag = if (state.isPlaying) 1 else 0
        val title = state.title.take(28).replace("\"", "'")
        val json = """{"t":"media","p":$playFlag,"v":${state.volumePercent},"n":"$title"}"""
        return json.toByteArray(Charsets.UTF_8)
    }

    private fun dispatchKey(keyCode: Int) {
        val am = audioManager ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    private fun readVolumePercent(am: AudioManager): Int {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toFloat() / max.toFloat()) * 100f).roundToInt()
    }
}
