package dev.cadrin.feature.store

import dev.cadrin.core.model.CuratedStoreCatalog
import dev.cadrin.core.model.EssentialFeatureKey
import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.LoaderSummary
import dev.cadrin.core.model.StoreCategory
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchStorageAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CuratedStoreCatalogTest {

    @Test
    fun allCuratedAppsMeet60HzAnd250KbBudget() {
        val apps = CuratedStoreCatalog.apps
        assertTrue(apps.size >= 9)
        assertEquals(apps.size, apps.map { it.id }.toSet().size)
        assertEquals(apps.size, apps.map { it.packageName }.toSet().size)

        apps.forEach { app ->
            assertTrue("${app.name} fps below 60", app.measuredFps >= CuratedStoreCatalog.MIN_CURATED_FPS)
            assertTrue("${app.name} exceeds 250 KB", app.sizeKb in 1..CuratedStoreCatalog.MAX_CURATED_SIZE_KB)
        }
    }

    @Test
    fun catalogCoversAllWorkingEssentialsAndGames() {
        val essentials = CuratedStoreCatalog.filter(StoreCategory.ESSENTIALS)
        val keys = essentials.mapNotNull { it.essentialKey }.toSet()
        assertEquals(EssentialFeatureKey.entries.toSet(), keys)

        val games = CuratedStoreCatalog.filter(StoreCategory.GAMES)
        assertTrue("Expected at least 3 games", games.size >= 3)
    }

    @Test
    fun enforcesSlotCeilingWhileAllowingInPlaceUpdates() {
        val navApp = CuratedStoreCatalog.byId("vector-nav")!!
        val pongApp = CuratedStoreCatalog.byId("raster-pong")!!
        val fullLoader = LoaderSummary(
            stubVersion = 8L,
            abiMinor = 2,
            hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            loaderCrc = 1L,
            apps = listOf(
                InstalledAppSlot(0, navApp.packageName, 100L, 11L),
                InstalledAppSlot(1, "Other App", 100L, 22L),
            ),
            totalAppSlots = 2,
        )
        val breakdown = WatchStorageAnalyzer.analyze(WatchHardwareModel.WATCH_PRO_2, fullLoader)

        // Updating an already-installed package succeeds even when slots are full
        assertTrue(CuratedStoreCatalog.canFitOnWatch(navApp, breakdown))
        // Installing a brand-new package is blocked when all slots are occupied
        assertFalse(CuratedStoreCatalog.canFitOnWatch(pongApp, breakdown))
    }

    @Test
    fun realWp2aBinariesConfiguredInWatchAppsAssets() {
        val expectedBuilt = mapOf(
            "opencode-agent" to "watch-apps/opencode.wp2app",
            "gemini-watch" to "watch-apps/gemini.wp2app",
            "chatgpt-watch" to "watch-apps/chatgpt.wp2app",
            "claude-watch" to "watch-apps/claude.wp2app",
            "whatsapp-watch" to "watch-apps/whatsapp.wp2app",
            "telegram-watch" to "watch-apps/telegram.wp2app",
            "flash-vault" to "watch-apps/flash-vault.wp2app",
            "vector-nav" to "watch-apps/vector-nav.wp2app",
            "raster-pong" to "watch-apps/raster-pong.wp2app",
            "atmos-dial" to "watch-apps/atmos-dial.wp2app",
            "orbit-dodge" to "watch-apps/orbit-dodge.wp2app",
            "pulse-grid" to "watch-apps/pulse-grid.wp2app",
        )
        expectedBuilt.forEach { (id, assetPath) ->
            val app = CuratedStoreCatalog.byId(id)!!
            assertEquals(assetPath, app.binaryAssetPath)
            assertTrue("${app.name} should report hasRealBinary", app.hasRealBinary)
        }
    }

    @Test
    fun matchesLegacyAliasPackageNamesInWatchSlots() {
        val flashVault = CuratedStoreCatalog.findByPackage("cadrin.sys.storage")
        assertEquals("flash-vault", flashVault?.id)

        val rasterPong = CuratedStoreCatalog.findByPackage("cadrin.arcade.pong")
        assertEquals("raster-pong", rasterPong?.id)

        val fullLoader = LoaderSummary(
            stubVersion = 11L,
            abiMinor = 4,
            hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            loaderCrc = 1L,
            apps = listOf(
                InstalledAppSlot(0, "cadrin.sys.storage", 101L, 11L),
            ),
            totalAppSlots = 1,
        )
        val breakdown = WatchStorageAnalyzer.analyze(WatchHardwareModel.WATCH_PRO_2, fullLoader)
        assertTrue(CuratedStoreCatalog.canFitOnWatch(flashVault!!, breakdown))
    }
}
