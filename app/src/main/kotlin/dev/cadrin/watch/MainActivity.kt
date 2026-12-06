package dev.cadrin.watch

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.design.theme.CadrinThemeMode
import dev.cadrin.feature.essentials.EssentialsBus
import dev.cadrin.watch.perf.JankStatsTracker
import dev.cadrin.watch.ui.CadrinRoot
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var essentialsBus: EssentialsBus

    private lateinit var jankTracker: JankStatsTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        essentialsBus.handleDeepLink(intent?.data)

        jankTracker = JankStatsTracker(window)

        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val jankSnapshot by jankTracker.snapshot.collectAsStateWithLifecycle()

            val themeMode = CadrinThemeMode.fromStored(uiState.settings.themeMode)
            CadrinTheme(
                themeMode = themeMode,
                dynamicColorOptIn = uiState.settings.dynamicColorOptIn,
                forceReducedMotion = uiState.settings.reducedMotionOverride,
            ) {
                val isDark = CadrinTheme.isDark
                DisposableEffect(isDark) {
                    val style = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = style,
                        navigationBarStyle = style,
                    )
                    onDispose { }
                }

                CadrinRoot(
                    jankSnapshot = jankSnapshot,
                    viewModel = viewModel,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        essentialsBus.handleDeepLink(intent.data)
    }

    override fun onResume() {
        super.onResume()
        if (::jankTracker.isInitialized) {
            jankTracker.setTrackingEnabled(true)
        }
    }

    override fun onPause() {
        if (::jankTracker.isInitialized) {
            jankTracker.setTrackingEnabled(false)
        }
        super.onPause()
    }
}
