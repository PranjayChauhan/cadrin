package dev.cadrin.core.model

enum class WatchHardwareModel(val label: String, val displayDiameterPx: Int, val flashCapacityBytes: Long) {
    WATCH_PRO_2(label = "Watch Pro 2", displayDiameterPx = 466, flashCapacityBytes = 9_437_184L),
    WATCH_3_PRO(label = "Watch 3 Pro", displayDiameterPx = 466, flashCapacityBytes = 9_437_184L),
    UNKNOWN(label = "Watch", displayDiameterPx = 466, flashCapacityBytes = 9_437_184L);

    companion object {
        fun fromAdvertisedName(name: String?): WatchHardwareModel = when {
            name == null -> UNKNOWN
            Regex("watch\\s*(3\\s*pro|pro\\s*3)", RegexOption.IGNORE_CASE).containsMatchIn(name) -> WATCH_3_PRO
            name.contains("watch pro 2", ignoreCase = true) || name.contains("cmf watch", ignoreCase = true) -> WATCH_PRO_2
            else -> UNKNOWN
        }
    }
}

data class WatchIdentity(
    val idHash: String,
    val displayName: String,
    val hardwareModel: WatchHardwareModel,
    val macAddress: String? = null,
    val isBonded: Boolean = false,
)

data class InstalledAppSlot(
    val slot: Int,
    val packageName: String,
    val versionCode: Long,
    val imageCrc: Long,
    val isLoader: Boolean = false,
)

data class LoaderSummary(
    val stubVersion: Long,
    val abiMinor: Int?,
    val hardwareModel: WatchHardwareModel,
    val loaderCrc: Long?,
    val apps: List<InstalledAppSlot>,
    val totalAppSlots: Int,
) {
    val isPatchedFirmware: Boolean get() = stubVersion > 0L
}

enum class WatchErrorKind {
    BLUETOOTH_OFF,
    PERMISSION_MISSING,
    WATCH_NOT_FOUND,
    GATT_FAILURE,
    HANDSHAKE_TIMEOUT,
    HANDSHAKE_REFUSED,
    LINK_DROPPED,
}

data class WatchError(
    val kind: WatchErrorKind,
    val detail: String? = null,
    val gattStatus: Int? = null,
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Scanning : ConnectionState
    data class Connecting(val watchName: String) : ConnectionState
    data class Handshaking(val watchName: String) : ConnectionState
    data class Connected(
        val watch: WatchIdentity,
        val loader: LoaderSummary?,
        val mtu: Int,
        val rssi: Int? = null,
        val connectedAtEpochMs: Long = System.currentTimeMillis(),
        val isDemoMode: Boolean = false,
    ) : ConnectionState
    data class Reconnecting(
        val watchName: String,
        val attempt: Int,
        val nextRetryInSeconds: Int,
    ) : ConnectionState
    data class Failed(val error: WatchError) : ConnectionState
}

data class JankSnapshot(
    val totalFrames: Long = 0L,
    val jankyFrames: Long = 0L,
    val worstFrameMs: Double = 0.0,
) {
    val jankPercent: Float
        get() = if (totalFrames == 0L) 0f else (jankyFrames.toFloat() / totalFrames.toFloat()) * 100f
}
