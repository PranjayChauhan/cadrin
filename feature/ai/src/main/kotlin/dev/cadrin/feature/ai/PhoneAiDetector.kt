package dev.cadrin.feature.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.speech.RecognizerIntent
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cadrin.core.model.PhoneAiAppStatus
import dev.cadrin.core.model.PhoneAiProvider
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Play-compliant detector for supported phone AI assistant apps using explicit `<queries>` entries.
 */
@Singleton
class PhoneAiDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun detectAll(configuredNames: Set<String>): List<PhoneAiAppStatus> {
        val pm = context.packageManager
        return PhoneAiProvider.entries.map { provider ->
            val info = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(provider.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(provider.packageName, 0)
                }
            }.getOrNull()
            PhoneAiAppStatus(
                provider = provider,
                installed = info != null,
                versionName = info?.versionName,
                configuredForWrist = provider.name in configuredNames,
            )
        }
    }

    fun isSpeechRecognitionAvailable(): Boolean {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        return intent.resolveActivity(context.packageManager) != null
    }

    fun buildSpeechIntent(promptHint: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, promptHint)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    fun buildLaunchOrInstallIntent(provider: PhoneAiProvider, promptText: String? = null): Intent {
        val pm = context.packageManager
        if (!promptText.isNullOrBlank()) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage(provider.packageName)
                putExtra(Intent.EXTRA_TEXT, promptText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (sendIntent.resolveActivity(pm) != null) {
                return sendIntent
            }
        }
        val launch = pm.getLaunchIntentForPackage(provider.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launch != null) return launch

        return Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=${provider.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
