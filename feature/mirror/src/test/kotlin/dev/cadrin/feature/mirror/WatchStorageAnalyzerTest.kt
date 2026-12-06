package dev.cadrin.feature.mirror

import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.LoaderSummary
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchStorageAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchStorageAnalyzerTest {

    @Test
    fun calculatesNineMegabyteFlashAndSmartSuggestionForUnusedApps() {
        val loader = LoaderSummary(
            stubVersion = 8L,
            abiMinor = 2,
            hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            loaderCrc = 0x1234L,
            apps = listOf(
                InstalledAppSlot(0, "cadrin.dial.mono", 102L, 0x1111L),
                InstalledAppSlot(1, "cadrin.nav.tbt", 100L, 0x2222L),
                InstalledAppSlot(2, "cadrin.arcade.pong", 104L, 0x3333L),
                InstalledAppSlot(3, "cadrin.timer.metro", 101L, 0x4444L),
            ),
            totalAppSlots = 16,
        )

        val breakdown = WatchStorageAnalyzer.analyze(WatchHardwareModel.WATCH_PRO_2, loader)
        assertEquals(9_437_184L, breakdown.totalFlashBytes)
        assertEquals(4, breakdown.usedSlots)
        assertEquals(16, breakdown.totalSlots)
        assertTrue(breakdown.freeBytes > 0L)
        assertEquals(
            breakdown.totalFlashBytes,
            breakdown.systemReservedBytes + breakdown.watchFacesBytes + breakdown.appsBytes + breakdown.freeBytes,
        )

        val suggestion = breakdown.suggestion
        assertNotNull(suggestion)
        requireNotNull(suggestion)
        assertEquals(listOf(2, 3), suggestion.candidateSlots)
        assertTrue(suggestion.headline.contains("Remove 2 unused apps"))
    }

    @Test
    fun emitsNoSuggestionWhenAllSlotsAreActivelyUsed() {
        val loader = LoaderSummary(
            stubVersion = 8L,
            abiMinor = 2,
            hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            loaderCrc = 0x1234L,
            apps = listOf(
                InstalledAppSlot(0, "cadrin.dial.mono", 102L, 0x1111L),
                InstalledAppSlot(1, "cadrin.nav.tbt", 100L, 0x2222L),
            ),
            totalAppSlots = 16,
        )

        val breakdown = WatchStorageAnalyzer.analyze(WatchHardwareModel.WATCH_PRO_2, loader)
        assertNull(breakdown.suggestion)
    }

    @Test
    fun resolvesFriendlyNamesWithoutFalselyFlaggingSlotTwoAsIdle() {
        val loader = LoaderSummary(
            stubVersion = 11L,
            abiMinor = 4,
            hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            loaderCrc = 0x1234L,
            apps = listOf(
                InstalledAppSlot(0, "OpenCode", 7L, 0x1111L),
                InstalledAppSlot(1, "cadrin.sys.storage", 101L, 0x2222L),
                InstalledAppSlot(2, "cadrin.msg.reply", 110L, 0x3333L),
                InstalledAppSlot(4, "Telegram", 111L, 0x4444L),
            ),
            totalAppSlots = 16,
        )

        val breakdown = WatchStorageAnalyzer.analyze(WatchHardwareModel.WATCH_PRO_2, loader)
        assertEquals(listOf("OpenCode", "Flash Vault", "Pulse Reply", "Telegram"), breakdown.appBreakdowns.map { it.displayName })
        assertNull(breakdown.suggestion)
    }
}
