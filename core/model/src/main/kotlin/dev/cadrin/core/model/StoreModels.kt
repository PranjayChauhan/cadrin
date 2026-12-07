package dev.cadrin.core.model

enum class StoreCategory(val label: String) {
    ALL("All"),
    INSTALLED("Installed"),
    ESSENTIALS("Essentials"),
    GAMES("Games"),
}

enum class WatchPreviewKind {
    AI_AGENT,
    AI_GEMINI,
    AI_CHATGPT,
    AI_CLAUDE,
    TURN_BY_TURN,
    WHATSAPP,
    TELEGRAM,
    WEATHER_RADAR,
    STORAGE_CLEANER,
    PONG_60HZ,
    ORBIT_DODGE,
    PULSE_GRID,
}

enum class EssentialFeatureKey {
    NAV,
    WHATSAPP,
    TELEGRAM,
    WEATHER,
    STORAGE,
}

data class CuratedWatchApp(
    val id: String,
    val packageName: String,
    val name: String,
    val tagline: String,
    val description: String,
    val category: StoreCategory,
    val versionName: String,
    val versionCode: Long,
    val measuredFps: Int,
    val sizeKb: Int,
    val batteryImpact: BatteryImpact,
    val previewKind: WatchPreviewKind,
    val highlights: List<String>,
    val essentialKey: EssentialFeatureKey? = null,
    val accentTag: String,
    val binaryAssetPath: String? = null,
    val packageAliases: List<String> = emptyList(),
) {
    val sizeBytes: Long get() = sizeKb * 1_024L
    val fpsLabel: String get() = "${measuredFps}Hz"
    val sizeLabel: String get() = "${sizeKb} KB"
    val hasRealBinary: Boolean get() = binaryAssetPath != null

    fun matchesPackage(pkg: String): Boolean {
        val normalized = pkg.trim()
        if (normalized.equals(packageName, ignoreCase = true)) return true
        return packageAliases.any { it.equals(normalized, ignoreCase = true) }
    }
}

/**
 * Curated catalog of lightweight watch apps engineered for the 9.0 MB NOR flash
 * and 466x466 circular AMOLED display. Every entry stays under 250 KB.
 */
object CuratedStoreCatalog {
    const val MAX_CURATED_SIZE_KB: Int = 250
    const val MIN_CURATED_FPS: Int = 60

    val apps: List<CuratedWatchApp> = listOf(
        CuratedWatchApp(
            id = "opencode-agent",
            packageName = "OpenCode",
            name = "OpenCode",
            tagline = "Voice prompts, tool approvals, and live agent status on your wrist",
            description = "Connects your CMF Watch directly to Cadrin AI Hub & Laptop Bridge over ABI 1.1 BLE frames for real-time coding prompts, approval decisions, and streaming replies.",
            category = StoreCategory.ESSENTIALS,
            versionName = "0.7.0",
            versionCode = 7L,
            measuredFps = 60,
            sizeKb = 57,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.AI_AGENT,
            highlights = listOf(
                "Bundled WP2A binary (57 KB) ready to install over STUB BLE",
                "Two-way R1Q / R1A bridge for Phone AI and Laptop OpenCode sessions",
                "Smooth LVGL OLED interface with crown-scrollable results",
            ),
            essentialKey = null,
            accentTag = "AI Agent",
            binaryAssetPath = "watch-apps/opencode.wp2app",
            packageAliases = listOf("opencode", "cadrin.ai.opencode"),
        ),
        CuratedWatchApp(
            id = "gemini-watch",
            packageName = "Gemini",
            name = "Gemini",
            tagline = "Google Gemini on your wrist with MatrixDotLoader & streaming replies",
            description = "Dedicated Nothing Watch OS Gemini client with official sparkle mark, curated quick prompts, voice handoff, and 60 ms word-by-word response streaming over BLE.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.0.1",
            versionCode = 101L,
            measuredFps = 60,
            sizeKb = 48,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.AI_GEMINI,
            highlights = listOf(
                "Dedicated Gemini WP2A binary (48 KB) with official gradient sparkle icon",
                "transitions.dev MatrixDotLoader thinking state + 60 ms StreamingText",
                "Connects to Cadrin AI Hub with optional live Gemini API key support",
            ),
            essentialKey = null,
            accentTag = "AI Agent",
            binaryAssetPath = "watch-apps/gemini.wp2app",
            packageAliases = listOf("gemini", "cadrin.ai.gemini"),
        ),
        CuratedWatchApp(
            id = "chatgpt-watch",
            packageName = "ChatGPT",
            name = "ChatGPT",
            tagline = "OpenAI ChatGPT on your wrist with emerald OLED status & quick prompts",
            description = "Dedicated Nothing Watch OS ChatGPT client with official emerald OpenAI mark, instant wrist prompts, animated MatrixDotLoader, and live BLE response streaming.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.0.1",
            versionCode = 101L,
            measuredFps = 60,
            sizeKb = 48,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.AI_CHATGPT,
            highlights = listOf(
                "Dedicated ChatGPT WP2A binary (48 KB) with official emerald OpenAI icon",
                "transitions.dev MatrixDotLoader thinking state + 60 ms StreamingText",
                "Connects to Cadrin AI Hub with optional live OpenAI API key support",
            ),
            essentialKey = null,
            accentTag = "AI Agent",
            binaryAssetPath = "watch-apps/chatgpt.wp2app",
            packageAliases = listOf("chatgpt", "cadrin.ai.chatgpt"),
        ),
        CuratedWatchApp(
            id = "claude-watch",
            packageName = "Claude",
            name = "Claude",
            tagline = "Anthropic Claude on your wrist with terracotta starburst & clear reasoning",
            description = "Dedicated Nothing Watch OS Claude client with official terracotta starburst icon, quick planning prompts, animated MatrixDotLoader, and smooth wrist streaming.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.0.1",
            versionCode = 101L,
            measuredFps = 60,
            sizeKb = 48,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.AI_CLAUDE,
            highlights = listOf(
                "Dedicated Claude WP2A binary (48 KB) with official terracotta starburst icon",
                "transitions.dev MatrixDotLoader thinking state + 60 ms StreamingText",
                "Connects to Cadrin AI Hub with optional live Anthropic API key support",
            ),
            essentialKey = null,
            accentTag = "AI Agent",
            binaryAssetPath = "watch-apps/claude.wp2app",
            packageAliases = listOf("claude", "cadrin.ai.claude"),
        ),
        CuratedWatchApp(
            id = "whatsapp-watch",
            packageName = "WhatsApp",
            name = "WhatsApp",
            tagline = "Dedicated WhatsApp inbox and one-tap emerald quick replies",
            description = "Surfaces incoming WhatsApp and WhatsApp Business chats in a focused emerald OLED interface with tactile preset replies sent natively via Android RemoteInput.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.1.6",
            versionCode = 116L,
            measuredFps = 60,
            sizeKb = 106,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.WHATSAPP,
            highlights = listOf(
                "Dedicated WhatsApp WP2A binary (106 KB) with Notification Mode & Link QR switch",
                "Zero cloud relay — reply tokens stay strictly in volatile phone RAM",
                "Pure #000000 Nothing OLED inbox (5 chats) with StreamingText & quick replies",
            ),
            essentialKey = EssentialFeatureKey.WHATSAPP,
            accentTag = "Messaging",
            binaryAssetPath = "watch-apps/whatsapp.wp2app",
            packageAliases = listOf("whatsapp", "cadrin.msg.whatsapp"),
        ),
        CuratedWatchApp(
            id = "telegram-watch",
            packageName = "Telegram",
            name = "Telegram",
            tagline = "Dedicated Telegram chat reader and sky-blue quick replies",
            description = "Delivers incoming Telegram chats and channels in a crisp sky-blue dark interface with instant preset replies routed through Android RemoteInput.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.1.6",
            versionCode = 116L,
            measuredFps = 60,
            sizeKb = 106,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.TELEGRAM,
            highlights = listOf(
                "Dedicated Telegram WP2A binary (106 KB) with Notification Mode & Link QR switch",
                "Filters exclusively for Telegram notifications with zero disk storage",
                "Pure #000000 Nothing OLED inbox (5 chats) with StreamingText & quick replies",
            ),
            essentialKey = EssentialFeatureKey.TELEGRAM,
            accentTag = "Messaging",
            binaryAssetPath = "watch-apps/telegram.wp2app",
            packageAliases = listOf("telegram", "cadrin.msg.telegram"),
        ),
        CuratedWatchApp(
            id = "vector-nav",
            packageName = "Vector Nav",
            name = "Vector Nav",
            tagline = "Minimalist Google Maps turn-by-turn cues on your wrist",
            description = "Mirrors active Google Maps navigation maneuvers onto the 466 px bezel with bold geometric arrows, distance readout, and unobtrusive wrist haptics.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.2.6",
            versionCode = 126L,
            measuredFps = 60,
            sizeKb = 116,
            batteryImpact = BatteryImpact.MODERATE,
            previewKind = WatchPreviewKind.TURN_BY_TURN,
            highlights = listOf(
                "Bundled WP2A binary (116 KB) with 2-column glowing arrow, 6×9 dot distance & route trail",
                "Outer r=207 orange-red progress arc, 17 perimeter dots & Signal Red STOP pill",
                "Mirrors live Google Maps maneuvers via opt-in Notification Access over BLE",
            ),
            essentialKey = EssentialFeatureKey.NAV,
            accentTag = "Navigation",
            binaryAssetPath = "watch-apps/vector-nav.wp2app",
            packageAliases = listOf("vector-nav", "cadrin.nav.tbt"),
        ),
        CuratedWatchApp(
            id = "flash-vault",
            packageName = "Flash Vault",
            name = "Flash Vault",
            tagline = "On-wrist 9.0 MB NOR flash inspector and installed slot viewer",
            description = "Monitors free NAND flash blocks, slot occupancy, and installed app versions right on the watch dial via Storage Service v1.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.0.6",
            versionCode = 106L,
            measuredFps = 60,
            sizeKb = 43,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.STORAGE_CLEANER,
            highlights = listOf(
                "Bundled WP2A binary (43 KB) querying live Storage Service v1",
                "2×8 dot-matrix slot grid, exact used/free MB readout & installed list",
                "Updates watch widget card with live free NAND flash & slot count",
            ),
            essentialKey = EssentialFeatureKey.STORAGE,
            accentTag = "System · 9 MB",
            binaryAssetPath = "watch-apps/flash-vault.wp2app",
            packageAliases = listOf("flash-vault", "cadrin.sys.storage"),
        ),
        CuratedWatchApp(
            id = "raster-pong",
            packageName = "Raster Pong",
            name = "Raster Pong",
            tagline = "Flicker-free LVGL crown-driven paddle duel built for round glass",
            description = "Smooth dirty-rectangle LVGL arcade physics tuned for rotary crown and touch control with tactile bounce haptics and persisted win tracking.",
            category = StoreCategory.GAMES,
            versionName = "1.0.8",
            versionCode = 108L,
            measuredFps = 60,
            sizeKb = 40,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.PONG_60HZ,
            highlights = listOf(
                "Bundled WP2A binary (40 KB) on pure #000000 court with dot-matrix net",
                "Supports both rotary digital crown spin and direct touch control",
                "Zero full-screen flicker with persisted win counter and bounce haptics",
            ),
            accentTag = "Arcade",
            binaryAssetPath = "watch-apps/raster-pong.wp2app",
            packageAliases = listOf("raster-pong", "cadrin.arcade.pong"),
        ),
        CuratedWatchApp(
            id = "atmos-dial",
            packageName = "Atmos Dial",
            name = "Atmos Dial",
            tagline = "Temperature, precipitation arc, and wind telemetry",
            description = "Delivers concise, high-legibility weather instrumentation powered by HTTPS Open-Meteo forecasts with zero tracking and zero background location drain.",
            category = StoreCategory.ESSENTIALS,
            versionName = "1.0.5",
            versionCode = 105L,
            measuredFps = 60,
            sizeKb = 65,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.WEATHER_RADAR,
            highlights = listOf(
                "Bundled WP2A binary (65 KB) with 56×56 Nothing dot-matrix weather glyphs",
                "Privacy-first city presets — never requests background GPS",
                "Pure #000000 telemetry row for Feels, Rain %, Wind km/h & Sync pill",
            ),
            essentialKey = EssentialFeatureKey.WEATHER,
            accentTag = "Weather",
            binaryAssetPath = "watch-apps/atmos-dial.wp2app",
        ),
        CuratedWatchApp(
            id = "orbit-dodge",
            packageName = "Orbit Dodge",
            name = "Orbit Dodge",
            tagline = "Single-tap radial survival tuned to the circular 466 px perimeter",
            description = "Pilot a signal blip around a machined orbital track, flipping direction with a single tap or crown turn to weave past incoming orbital hazards.",
            category = StoreCategory.GAMES,
            versionName = "1.0.3",
            versionCode = 103L,
            measuredFps = 60,
            sizeKb = 38,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.ORBIT_DODGE,
            highlights = listOf(
                "Bundled WP2A binary (38 KB) on pure #000000 Nothing dial canvas",
                "One-tap or rotary crown direction flip for 30-second micro sessions",
                "Persists personal best score locally on watch flash",
            ),
            accentTag = "Arcade",
            binaryAssetPath = "watch-apps/orbit-dodge.wp2app",
        ),
        CuratedWatchApp(
            id = "pulse-grid",
            packageName = "Pulse Grid",
            name = "Pulse Grid",
            tagline = "Rhythmic 3x3 matrix memory sequences with crisp haptics",
            description = "Watch the 3x3 matrix pattern illuminate, feel the rhythmic cadence through wrist haptics, and tap back increasingly intricate sequences.",
            category = StoreCategory.GAMES,
            versionName = "1.0.3",
            versionCode = 103L,
            measuredFps = 60,
            sizeKb = 38,
            batteryImpact = BatteryImpact.LOW,
            previewKind = WatchPreviewKind.PULSE_GRID,
            highlights = listOf(
                "Bundled WP2A binary (38 KB) with 9 circular Nothing OS dot tiles",
                "Each grid step pairs crisp haptic feedback with high-contrast cells",
                "Persists highest level reached on watch flash",
            ),
            accentTag = "Puzzle",
            binaryAssetPath = "watch-apps/pulse-grid.wp2app",
        ),
    )

    fun byId(id: String): CuratedWatchApp? = apps.firstOrNull { it.id == id }

    fun findByPackage(packageName: String): CuratedWatchApp? =
        apps.firstOrNull { it.matchesPackage(packageName) }

    fun filter(category: StoreCategory): List<CuratedWatchApp> = when (category) {
        StoreCategory.ALL -> apps
        StoreCategory.INSTALLED -> apps
        else -> apps.filter { it.category == category }
    }

    fun canFitOnWatch(app: CuratedWatchApp, breakdown: WatchStorageBreakdown): Boolean {
        val alreadyInstalled = breakdown.appBreakdowns.any { app.matchesPackage(it.packageName) }
        if (alreadyInstalled) return true
        val hasSlot = breakdown.usedSlots < breakdown.totalSlots
        val hasFlash = breakdown.freeBytes >= app.sizeBytes
        return hasSlot && hasFlash
    }
}
