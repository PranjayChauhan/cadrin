package dev.cadrin.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an ART Baseline Profile covering cold start, onboarding lock-in,
 * Control Room mirror, Curated Store preview, and AI Hub switching.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(
        packageName = "dev.cadrin.watch",
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()

        device.findObject(By.text("Explore Demo Watch"))?.click()
        device.wait(Until.hasObject(By.text("Enter Control Room")), 4_000L)
        device.findObject(By.text("Enter Control Room"))?.click()

        device.wait(Until.hasObject(By.text("CHRONO")), 4_000L)
        listOf("CHRONO", "NAV", "DOT DIAL").forEach { preset ->
            device.findObject(By.text(preset))?.click()
            device.waitForIdle()
        }

        device.findObject(By.text("STORE"))?.click()
        device.waitForIdle()
        device.findObject(By.text("60HZ GAMES"))?.click()
        device.waitForIdle()
        device.findObject(By.text("ALL"))?.click()
        device.waitForIdle()
        device.findObject(By.text("Live Preview"))?.click()
        device.waitForIdle()
        device.pressBack()
        device.waitForIdle()

        device.findObject(By.text("AI"))?.click()
        device.waitForIdle()
        device.findObject(By.text("LAPTOP BRIDGE"))?.click()
        device.waitForIdle()
        device.findObject(By.text("PHONE AI"))?.click()
        device.waitForIdle()

        device.findObject(By.text("WATCH"))?.click()
        device.waitForIdle()
    }
}
