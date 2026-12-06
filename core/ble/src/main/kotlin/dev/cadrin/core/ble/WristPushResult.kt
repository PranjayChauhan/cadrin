package dev.cadrin.core.ble

sealed interface WristPushResult {
    data class Delivered(val frameCount: Int) : WristPushResult
    data object NoActiveWatchApp : WristPushResult
    data object NotConnected : WristPushResult
    data class Failed(val reason: String) : WristPushResult
}
