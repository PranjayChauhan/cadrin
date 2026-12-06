package dev.cadrin.core.data

import dev.cadrin.core.data.db.ConnectionEventEntity
import dev.cadrin.core.data.db.PairedWatchEntity
import dev.cadrin.core.data.db.WatchDao
import dev.cadrin.core.data.prefs.CadrinPreferences
import dev.cadrin.core.data.prefs.UserSettings
import dev.cadrin.core.data.security.KeyVault
import dev.cadrin.core.model.LoaderSummary
import dev.cadrin.core.model.WatchIdentity
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class WatchRepository @Inject constructor(
    private val dao: WatchDao,
    private val keyVault: KeyVault,
    private val preferences: CadrinPreferences,
) {
    val settings: Flow<UserSettings> = preferences.settings

    val pairedWatches: Flow<List<WatchIdentity>> = dao.observePairedWatches()
        .map { entities -> entities.map { it.toIdentity() } }

    val recentEvents: Flow<List<ConnectionEventEntity>> = dao.observeRecentEvents(15)

    suspend fun findMostRecentWatch(): WatchIdentity? = dao.findMostRecent()?.toIdentity()

    suspend fun findWatchByHash(idHash: String): WatchIdentity? = dao.findByIdHash(idHash)?.toIdentity()

    suspend fun recordConnectedWatch(
        watch: WatchIdentity,
        loader: LoaderSummary?,
        isDemoMode: Boolean = false,
    ) {
        if (!isDemoMode) {
            dao.upsertWatch(
                PairedWatchEntity(
                    idHash = watch.idHash,
                    displayName = watch.displayName,
                    hardwareModelName = watch.hardwareModel.name,
                    macAddress = watch.macAddress,
                    isBonded = watch.isBonded,
                    stubVersion = loader?.stubVersion ?: 0L,
                    totalAppSlots = loader?.totalAppSlots ?: 8,
                    lastConnectedEpochMs = System.currentTimeMillis(),
                ),
            )
        }
        preferences.setActiveWatch(watch.idHash, demoMode = isDemoMode)
        preferences.setOnboardingCompleted(true)
        logEvent(
            watchIdHash = watch.idHash,
            eventType = if (isDemoMode) "DEMO_LINK" else "CONNECTED",
            detail = "${watch.displayName} (${watch.hardwareModel.label})",
        )
    }

    suspend fun forgetWatch(idHash: String) {
        keyVault.clearSecret(idHash)
        dao.deleteWatch(idHash)
        preferences.setActiveWatch(null, demoMode = false)
    }

    suspend fun completeOnboarding() {
        preferences.setOnboardingCompleted(true)
    }

    suspend fun resetOnboarding() {
        preferences.setOnboardingCompleted(false)
    }

    fun readChannelSecret(watchIdHash: String): String? = keyVault.readSecret(watchIdHash)

    fun saveChannelSecret(watchIdHash: String, secretHex: String) {
        keyVault.saveSecret(watchIdHash, secretHex)
    }

    fun clearChannelSecret(watchIdHash: String) {
        keyVault.clearSecret(watchIdHash)
    }

    fun readBridgeApiToken(): String? = keyVault.readSecret(BRIDGE_TOKEN_KEY_ID)

    fun saveBridgeApiToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            keyVault.clearSecret(BRIDGE_TOKEN_KEY_ID)
        } else {
            keyVault.saveSecret(BRIDGE_TOKEN_KEY_ID, trimmed)
        }
    }

    fun clearBridgeApiToken() {
        keyVault.clearSecret(BRIDGE_TOKEN_KEY_ID)
    }

    fun readProviderApiKey(providerId: String): String? =
        keyVault.readSecret("ai_key_${providerId.lowercase()}")

    fun saveProviderApiKey(providerId: String, key: String) {
        val id = "ai_key_${providerId.lowercase()}"
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            keyVault.clearSecret(id)
        } else {
            keyVault.saveSecret(id, trimmed)
        }
    }

    fun clearProviderApiKey(providerId: String) {
        keyVault.clearSecret("ai_key_${providerId.lowercase()}")
    }

    suspend fun saveBridgeBaseUrl(url: String) {
        preferences.setBridgeBaseUrl(url)
    }

    suspend fun setBridgeAutoPushToWatch(enabled: Boolean) {
        preferences.setBridgeAutoPushToWatch(enabled)
    }

    suspend fun setPreferredPhoneAiProvider(providerName: String) {
        preferences.setPreferredPhoneAiProvider(providerName)
    }

    suspend fun markPhoneAiConfigured(providerName: String, configured: Boolean) {
        preferences.markPhoneAiConfigured(providerName, configured)
    }

    suspend fun setThemeMode(mode: String) {
        preferences.setThemeMode(mode)
    }

    suspend fun setDynamicColorOptIn(enabled: Boolean) {
        preferences.setDynamicColorOptIn(enabled)
    }

    suspend fun setSelectedWeatherCityId(cityId: String) {
        preferences.setSelectedWeatherCityId(cityId)
    }

    suspend fun setQuickReplyPresets(presets: List<String>) {
        preferences.setQuickReplyPresets(presets)
    }

    suspend fun logEvent(watchIdHash: String, eventType: String, detail: String) {
        dao.insertEvent(
            ConnectionEventEntity(
                watchIdHash = watchIdHash,
                eventType = eventType,
                detail = detail,
                timestampEpochMs = System.currentTimeMillis(),
            ),
        )
        dao.pruneOldEvents()
    }

    companion object {
        private const val BRIDGE_TOKEN_KEY_ID = "cadrin-bridge-bearer-v1"

        fun hashAddress(macAddress: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(macAddress.uppercase().toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
