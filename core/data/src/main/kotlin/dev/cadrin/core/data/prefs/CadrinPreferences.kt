package dev.cadrin.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cadrinDataStore: DataStore<Preferences> by preferencesDataStore(name = "cadrin_prefs")

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val activeWatchIdHash: String? = null,
    val demoMode: Boolean = false,
    val reducedMotionOverride: Boolean = false,
    val soundEffectsEnabled: Boolean = true,
    val bridgeBaseUrl: String = "http://localhost:8787",
    val bridgeAutoPushToWatch: Boolean = true,
    val preferredPhoneAiProvider: String = "GEMINI",
    val configuredPhoneAiProviders: Set<String> = emptySet(),
    val themeMode: String = "DARK",
    val dynamicColorOptIn: Boolean = false,
    val selectedWeatherCityId: String = "sf",
    val quickReplyPresets: List<String> = DEFAULT_QUICK_REPLIES,
) {
    companion object {
        val DEFAULT_QUICK_REPLIES: List<String> = listOf(
            "On my way",
            "Call in 5 min",
            "Got it",
            "In a meeting",
        )
    }
}

class CadrinPreferences(context: Context) {
    private val dataStore = context.cadrinDataStore

    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val rawReplies = prefs[KEY_QUICK_REPLIES]
        val replies = if (rawReplies.isNullOrBlank()) {
            UserSettings.DEFAULT_QUICK_REPLIES
        } else {
            rawReplies.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { UserSettings.DEFAULT_QUICK_REPLIES }
        }
        UserSettings(
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            activeWatchIdHash = prefs[KEY_ACTIVE_WATCH_ID],
            demoMode = prefs[KEY_DEMO_MODE] ?: false,
            reducedMotionOverride = prefs[KEY_REDUCED_MOTION] ?: false,
            soundEffectsEnabled = prefs[KEY_SOUND_EFFECTS] ?: true,
            bridgeBaseUrl = prefs[KEY_BRIDGE_BASE_URL] ?: "http://localhost:8787",
            bridgeAutoPushToWatch = prefs[KEY_BRIDGE_AUTO_PUSH] ?: true,
            preferredPhoneAiProvider = prefs[KEY_PREFERRED_PHONE_AI] ?: "GEMINI",
            configuredPhoneAiProviders = prefs[KEY_CONFIGURED_PHONE_AI] ?: emptySet(),
            themeMode = prefs[KEY_THEME_MODE] ?: "DARK",
            dynamicColorOptIn = prefs[KEY_DYNAMIC_COLOR] ?: false,
            selectedWeatherCityId = prefs[KEY_WEATHER_CITY] ?: "sf",
            quickReplyPresets = replies,
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[KEY_ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setActiveWatch(idHash: String?, demoMode: Boolean = false) {
        dataStore.edit { prefs ->
            if (idHash == null) {
                prefs.remove(KEY_ACTIVE_WATCH_ID)
            } else {
                prefs[KEY_ACTIVE_WATCH_ID] = idHash
            }
            prefs[KEY_DEMO_MODE] = demoMode
        }
    }

    suspend fun setReducedMotionOverride(enabled: Boolean) {
        dataStore.edit { it[KEY_REDUCED_MOTION] = enabled }
    }

    suspend fun setBridgeBaseUrl(url: String) {
        dataStore.edit { it[KEY_BRIDGE_BASE_URL] = url.trim() }
    }

    suspend fun setBridgeAutoPushToWatch(enabled: Boolean) {
        dataStore.edit { it[KEY_BRIDGE_AUTO_PUSH] = enabled }
    }

    suspend fun setPreferredPhoneAiProvider(providerName: String) {
        dataStore.edit { it[KEY_PREFERRED_PHONE_AI] = providerName }
    }

    suspend fun markPhoneAiConfigured(providerName: String, configured: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_CONFIGURED_PHONE_AI]?.toMutableSet() ?: mutableSetOf()
            if (configured) current.add(providerName) else current.remove(providerName)
            prefs[KEY_CONFIGURED_PHONE_AI] = current
        }
    }

    suspend fun setThemeMode(mode: String) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.uppercase() }
    }

    suspend fun setDynamicColorOptIn(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setSelectedWeatherCityId(cityId: String) {
        dataStore.edit { it[KEY_WEATHER_CITY] = cityId }
    }

    suspend fun setQuickReplyPresets(presets: List<String>) {
        val cleaned = presets.map { it.trim() }.filter { it.isNotEmpty() }.take(6)
        dataStore.edit {
            it[KEY_QUICK_REPLIES] = cleaned.joinToString("\n")
        }
    }

    companion object {
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_ACTIVE_WATCH_ID = stringPreferencesKey("active_watch_id")
        private val KEY_DEMO_MODE = booleanPreferencesKey("demo_mode")
        private val KEY_REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        private val KEY_SOUND_EFFECTS = booleanPreferencesKey("sound_effects")
        private val KEY_BRIDGE_BASE_URL = stringPreferencesKey("bridge_base_url")
        private val KEY_BRIDGE_AUTO_PUSH = booleanPreferencesKey("bridge_auto_push")
        private val KEY_PREFERRED_PHONE_AI = stringPreferencesKey("preferred_phone_ai")
        private val KEY_CONFIGURED_PHONE_AI = stringSetPreferencesKey("configured_phone_ai")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_opt_in")
        private val KEY_WEATHER_CITY = stringPreferencesKey("weather_city_id")
        private val KEY_QUICK_REPLIES = stringPreferencesKey("quick_reply_presets")
    }
}
