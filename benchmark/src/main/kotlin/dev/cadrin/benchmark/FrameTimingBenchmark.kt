package dev.cadrin.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures real Compose frame timings across Onboarding -> Demo Lock-In -> Control Room ->
 * Curated App Store preview -> AI Hub -> Light/Dark theme switch.
 */
@RunWith(AndroidJUnit4::class)
class FrameTimingBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun onboardingAndShellFrameTiming() = benchmarkRule.measureRepeated(
        packageName = "dev.cadrin.watch",
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 4,
        startupMode = StartupMode.WARM,
    ) {
        startActivityAndWait()

        device.findObject(By.text("Explore Demo Watch"))?.click()
        device.wait(Until.hasObject(By.text("Enter Control Room")), 4_000L)
        device.findObject(By.text("Enter Control Room"))?.click()

        device.wait(Until.hasObject(By.text("CHRONO")), 4_000L)
        listOf("CHRONO", "NAV", "AI", "DOT DIAL").forEach { preset ->
            device.findObject(By.text(preset))?.click()
            device.waitForIdle()
        }

        // Exercise Curated App Store filters + live circular detail preview
        device.findObject(By.text("STORE"))?.click()
        device.waitForIdle()
        listOf("ESSENTIALS", "60HZ GAMES", "ALL").forEach { cat ->
            device.findObject(By.text(cat))?.click()
            device.waitForIdle()
        }
        device.findObject(By.text("Live Preview"))?.click()
        device.waitForIdle()
        device.pressBack()
        device.waitForIdle()

        // Exercise AI Hub segment toggle & Bridge Simulator card rendering
        device.findObject(By.text("AI"))?.click()
        device.waitForIdle()
        device.findObject(By.text("LAPTOP BRIDGE"))?.click()
        device.waitForIdle()
        device.findObject(By.text("Try Bridge Simulator"))?.click()
        device.waitForIdle()
        device.findObject(By.text("PHONE AI"))?.click()
        device.waitForIdle()

        device.findObject(By.text("WATCH"))?.click()
        device.waitForIdle()
    }
}
