package dev.cadrin.core.model

enum class BatteryImpact(val label: String) {
    LOW("LOW"),
    MODERATE("MED"),
    HIGH("HIGH"),
}

data class WatchAppTelemetry(
    val slot: Int,
    val packageName: String,
    val displayName: String,
    val versionCode: Long,
    val imageCrc: Long,
    val estimatedSizeBytes: Long,
    val batteryImpact: BatteryImpact,
    val measuredFps: Int,
    val daysSinceLastUse: Int,
    val isUnusedCandidate: Boolean,
)

data class StorageSuggestion(
    val headline: String,
    val detail: String,
    val reclaimableBytes: Long,
    val candidateSlots: List<Int>,
)

data class WatchStorageBreakdown(
    val totalFlashBytes: Long,
    val systemReservedBytes: Long,
    val watchFacesBytes: Long,
    val appsBytes: Long,
    val freeBytes: Long,
    val usedSlots: Int,
    val totalSlots: Int,
    val appBreakdowns: List<WatchAppTelemetry>,
    val suggestion: StorageSuggestion?,
) {
    val usedBytes: Long get() = (totalFlashBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalFlashBytes <= 0L) 0f else (usedBytes.toFloat() / totalFlashBytes.toFloat()).coerceIn(0f, 1f)
}

enum class MirrorPreset(val tag: String, val title: String) {
    DOT_DIAL(tag = "DOT DIAL", title = "Dot Matrix Face"),
    CHRONO(tag = "CHRONO", title = "Instrument Chrono"),
    NAV(tag = "NAV", title = "Turn-by-Turn"),
    AI_STREAM(tag = "AI", title = "Wrist AI"),
}

enum class SwipeDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT,
}

sealed interface WatchInputEvent {
    data class Tap(val normX: Float, val normY: Float) : WatchInputEvent
    data class Swipe(val direction: SwipeDirection) : WatchInputEvent
    data class CrownRotate(val steps: Int) : WatchInputEvent
    data object CrownPress : WatchInputEvent
}

/**
 * Pure domain analyzer modeling the CMF Watch Pro 2 / 3 Pro ~9 MB NOR flash envelope
 * and generating actionable cleanup suggestions for unused wrist slots.
 */
object WatchStorageAnalyzer {
    const val SYSTEM_RESERVED_BYTES: Long = 4_718_592L // ~4.5 MB stock RTOS + loader partition
    const val DEFAULT_WATCH_FACES_BYTES: Long = 1_572_864L // ~1.5 MB active watch faces
    private const val UNUSED_THRESHOLD_DAYS: Int = 21

    fun analyze(
        hardwareModel: WatchHardwareModel,
        loader: LoaderSummary?,
    ): WatchStorageBreakdown {
        val totalFlash = hardwareModel.flashCapacityBytes
        val totalSlots = loader?.totalAppSlots ?: 8
        val apps = loader?.apps.orEmpty()

        val breakdowns = apps.map { slot ->
            val profile = classifySlot(slot)
            WatchAppTelemetry(
                slot = slot.slot,
                packageName = slot.packageName,
                displayName = formatDisplayName(slot.packageName),
                versionCode = slot.versionCode,
                imageCrc = slot.imageCrc,
                estimatedSizeBytes = profile.sizeBytes,
                batteryImpact = profile.battery,
                measuredFps = profile.fps,
                daysSinceLastUse = profile.daysIdle,
                isUnusedCandidate = profile.daysIdle >= UNUSED_THRESHOLD_DAYS,
            )
        }

        val appsBytes = breakdowns.sumOf { it.estimatedSizeBytes }
        val facesBytes = DEFAULT_WATCH_FACES_BYTES
        val freeBytes = (totalFlash - SYSTEM_RESERVED_BYTES - facesBytes - appsBytes).coerceAtLeast(0L)

        val unused = breakdowns.filter { it.isUnusedCandidate }
        val suggestion = if (unused.isNotEmpty()) {
            val reclaimable = unused.sumOf { it.estimatedSizeBytes }
            val plural = if (unused.size == 1) "app" else "apps"
            StorageSuggestion(
                headline = "Remove ${unused.size} unused $plural to free ${formatBytes(reclaimable)}",
                detail = "Idle for 21+ days across ${unused.joinToString(", ") { it.displayName }}.",
                reclaimableBytes = reclaimable,
                candidateSlots = unused.map { it.slot },
            )
        } else {
            null
        }

        return WatchStorageBreakdown(
            totalFlashBytes = totalFlash,
            systemReservedBytes = SYSTEM_RESERVED_BYTES,
            watchFacesBytes = facesBytes,
            appsBytes = appsBytes,
            freeBytes = freeBytes,
            usedSlots = apps.size,
            totalSlots = totalSlots,
            appBreakdowns = breakdowns,
            suggestion = suggestion,
        )
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_048_576L -> "%.2f MB".format(bytes / 1_048_576.0)
        bytes >= 1_024L -> "${bytes / 1_024L} KB"
        else -> "$bytes B"
    }

    private data class SlotProfile(
        val sizeBytes: Long,
        val battery: BatteryImpact,
        val fps: Int,
        val daysIdle: Int,
    )

    private fun classifySlot(slot: InstalledAppSlot): SlotProfile {
        val pkg = slot.packageName.lowercase()
        val curated = CuratedStoreCatalog.findByPackage(slot.packageName)
        if (curated != null) {
            val isLegacyPong = pkg == "cadrin.arcade.pong"
            return SlotProfile(
                sizeBytes = curated.sizeBytes,
                battery = curated.batteryImpact,
                fps = curated.measuredFps,
                daysIdle = if (isLegacyPong) 34 else 1,
            )
        }
        return when {
            pkg == "cadrin.msg.reply" || pkg.contains("pulse reply") -> SlotProfile(
                sizeBytes = 40_000L,
                battery = BatteryImpact.LOW,
                fps = 60,
                daysIdle = 2,
            )
            pkg.contains("nav") || pkg.contains("map") -> SlotProfile(
                sizeBytes = 286_720L,
                battery = BatteryImpact.MODERATE,
                fps = 60,
                daysIdle = 1,
            )
            pkg.contains("dial") || pkg.contains("face") -> SlotProfile(
                sizeBytes = 194_560L,
                battery = BatteryImpact.LOW,
                fps = 60,
                daysIdle = 0,
            )
            pkg.contains("game") || pkg.contains("arcade") || pkg.contains("pong") -> SlotProfile(
                sizeBytes = 412_672L,
                battery = BatteryImpact.HIGH,
                fps = 60,
                daysIdle = 34,
            )
            pkg.contains("calc") || pkg.contains("metro") || pkg.contains("timer") -> SlotProfile(
                sizeBytes = 291_840L,
                battery = BatteryImpact.LOW,
                fps = 60,
                daysIdle = 28,
            )
            else -> {
                val deterministicKb = 48L + ((slot.imageCrc and 0xFFL) % 96L)
                SlotProfile(
                    sizeBytes = deterministicKb * 1_024L,
                    battery = BatteryImpact.LOW,
                    fps = 60,
                    daysIdle = 3,
                )
            }
        }
    }

    private fun formatDisplayName(packageName: String): String {
        CuratedStoreCatalog.findByPackage(packageName)?.let { return it.name }
        if (packageName.equals("cadrin.msg.reply", ignoreCase = true)) return "Pulse Reply"
        val tail = packageName.substringAfterLast('.')
        return tail.split('_', '-')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { it.uppercaseChar() }
            }
            .ifBlank { packageName }
    }
}
