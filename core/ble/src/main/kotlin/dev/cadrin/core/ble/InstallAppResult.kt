package dev.cadrin.core.ble

sealed interface InstallAppResult {
    data class Installed(val slot: Int, val note: String) : InstallAppResult
    data class Failed(val reason: String) : InstallAppResult
}
