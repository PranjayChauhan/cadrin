package dev.cadrin.core.protocol

object WatchUuids {
    const val CCCD = "00002902-0000-1000-8000-00805F9B34FB"

    // Shell AT channel used to retrieve the 16-byte channel secret K
    const val SHELL_WRITE = "77D4FF01-2FE2-2334-0D35-9CCD078F529C"
    const val SHELL_NOTIFY = "77D4FF02-2FE2-2334-0D35-9CCD078F529C"

    // Primary command & K-channel RPC characteristics
    const val CMD_WRITE = "0000FFF2-0000-1000-8000-00805F9B34FB"
    const val CMD_NOTIFY = "0000FFF1-0000-1000-8000-00805F9B34FB"

    // Stock dial transfer channel (used in Watch Face Studio phase)
    const val DIAL_WRITE = "02F00000-0000-0000-0000-00000000FFE1"
    const val DIAL_NOTIFY = "02F00000-0000-0000-0000-00000000FFE2"

    // Stock OTA channel
    const val OTA_WRITE = "02F00000-0000-0000-0000-00000000FF01"
    const val OTA_NOTIFY = "02F00000-0000-0000-0000-00000000FF02"

    val REQUIRED_CHARACTERISTICS: Set<String> = setOf(
        SHELL_WRITE,
        SHELL_NOTIFY,
        CMD_WRITE,
        CMD_NOTIFY,
    )

    val ALL_KNOWN_CHARACTERISTICS: Set<String> = REQUIRED_CHARACTERISTICS + setOf(
        DIAL_WRITE,
        DIAL_NOTIFY,
        OTA_WRITE,
        OTA_NOTIFY,
    )

    val NOTIFY_CHARACTERISTICS: List<String> = listOf(
        CMD_NOTIFY,
        SHELL_NOTIFY,
        DIAL_NOTIFY,
        OTA_NOTIFY,
    )
}
