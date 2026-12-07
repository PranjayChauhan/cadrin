package dev.cadrin.feature.essentials

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.ble.WristPushResult
import dev.cadrin.core.model.MediaDeckState
import dev.cadrin.core.model.NavManeuver
import dev.cadrin.core.model.NavTurnState
import dev.cadrin.core.model.QuickReplyThread
import dev.cadrin.core.model.WeatherCityPreset
import dev.cadrin.core.model.WeatherPresets
import dev.cadrin.core.model.WeatherSnapshot
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Privacy-first in-memory runtime bus backing Cadrin's working Essentials:
 * Google Maps Turn-by-Turn, WhatsApp/Telegram RemoteInput Quick Replies,
 * and HTTPS Open-Meteo Weather.
 *
 * Notification text and reply PendingIntents are never persisted to disk.
 */
@Singleton
class EssentialsBus @Inject constructor(
    @ApplicationContext private val context: Context,
    private val watchLinkManager: WatchLinkManager,
    private val mediaBridge: MediaControlBridge,
    private val weatherClient: WeatherClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _notificationAccessGranted = MutableStateFlow(checkNotificationAccess())
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    private val _navState = MutableStateFlow(NavTurnState())
    val navState: StateFlow<NavTurnState> = _navState.asStateFlow()

    private val _quickReplyThreads = MutableStateFlow<List<QuickReplyThread>>(emptyList())
    val quickReplyThreads: StateFlow<List<QuickReplyThread>> = _quickReplyThreads.asStateFlow()

    private val _mediaState = MutableStateFlow(mediaBridge.readCurrentState())
    val mediaState: StateFlow<MediaDeckState> = _mediaState.asStateFlow()

    private val _weatherState = MutableStateFlow(defaultSnapshot(WeatherPresets.cities.first()))
    val weatherState: StateFlow<WeatherSnapshot> = _weatherState.asStateFlow()

    private val _isFetchingWeather = MutableStateFlow(false)
    val isFetchingWeather: StateFlow<Boolean> = _isFetchingWeather.asStateFlow()

    private val _pendingDeepLinkAppId = MutableStateFlow<String?>(null)
    val pendingDeepLinkAppId: StateFlow<String?> = _pendingDeepLinkAppId.asStateFlow()

    private val volatileReplyActions = ConcurrentHashMap<String, InlineReplyHandle>()
    private var navDemoStep = 0

    init {
        observeWatchRequests()
    }

    private fun observeWatchRequests() {
        scope.launch {
            watchLinkManager.incomingWatchEvents.collect { raw ->
                val text = runCatching { raw.toString(Charsets.UTF_8) }.getOrNull() ?: return@collect
                if (!text.startsWith("{")) return@collect
                when (extractJsonStr(text, "t")) {
                    "wa_ready" -> {
                        syncThreadsToWatch("WhatsApp")
                    }
                    "tg_ready" -> {
                        syncThreadsToWatch("Telegram")
                    }
                    "reply" -> {
                        val app = extractJsonStr(text, "a") ?: "WhatsApp"
                        val sender = extractJsonStr(text, "s")
                        val reply = extractJsonStr(text, "r") ?: return@collect
                        val matching = _quickReplyThreads.value.filter { thread ->
                            val lbl = thread.appLabel.lowercase()
                            if (app.equals("Telegram", ignoreCase = true)) {
                                lbl.startsWith("telegram") || lbl.startsWith("tg")
                            } else {
                                lbl.startsWith("whatsapp") || lbl.startsWith("wa")
                            }
                        }
                        val target = matching.firstOrNull {
                            sender != null && it.sender.startsWith(sender.take(12), ignoreCase = true)
                        } ?: matching.firstOrNull()
                        sendQuickReply(target?.key, reply, targetAppLabel = app)
                    }
                    "nav_ready", "nav_sync" -> {
                        val cur = _navState.value
                        if (cur.active) {
                            watchLinkManager.sendWatchAppFrames(listOf(NavNotificationParser.encodeWatchFrame(cur)))
                        }
                    }
                    "nav_stop" -> {
                        _navState.value = NavTurnState()
                    }
                    "wx_ready", "wx_sync" -> {
                        watchLinkManager.sendWatchAppFrames(listOf(WeatherParser.encodeWatchFrame(_weatherState.value)))
                    }
                }
            }
        }
    }

    fun handleDeepLink(uri: Uri?) {
        val data = uri ?: return
        val scheme = data.scheme?.lowercase() ?: return
        val isCadrinScheme = scheme == "cadrin"
        val isWebScheme = (scheme == "https" || scheme == "http") &&
            data.host?.equals("cadrin.dev", ignoreCase = true) == true
        if (!isCadrinScheme && !isWebScheme) return

        val segment = data.lastPathSegment?.lowercase()
        val host = data.host?.lowercase()
        val isWa = segment == "wa" || segment == "whatsapp" || (isCadrinScheme && host == "wa")
        val isTg = segment == "tg" || segment == "telegram" || (isCadrinScheme && host == "tg")
        if (!isWa && !isTg) return

        refreshSystemBridges()
        val nFlag = if (_notificationAccessGranted.value) 1 else 0
        val appName = if (isWa) "WhatsApp" else "Telegram"
        val linkTag = if (isWa) "wa_linked" else "tg_linked"
        _pendingDeepLinkAppId.value = if (isWa) "whatsapp-watch" else "telegram-watch"

        scope.launch {
            val linkFrame = """{"t":"$linkTag","n":$nFlag}""".toByteArray(Charsets.UTF_8)
            watchLinkManager.sendWatchAppFrames(listOf(linkFrame))
            delay(60L)
            pushThreadsForApp(appName)
        }
    }

    fun consumeDeepLinkAppId() {
        _pendingDeepLinkAppId.value = null
    }

    fun refreshSystemBridges() {
        _notificationAccessGranted.value = checkNotificationAccess()
        _mediaState.value = mediaBridge.readCurrentState(_mediaState.value)
    }

    fun notificationAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openGoogleMapsIntent(): Intent {
        val launch = context.packageManager.getLaunchIntentForPackage(NavNotificationParser.GOOGLE_MAPS_PACKAGE)
        if (launch != null) {
            return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openMessagingAppIntent(isWhatsApp: Boolean): Intent {
        val packages = if (isWhatsApp) {
            listOf("com.whatsapp", "com.whatsapp.w4b")
        } else {
            listOf("org.telegram.messenger", "org.telegram.messenger.web")
        }
        for (pkg in packages) {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pkg = packages.first()
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    suspend fun syncThreadsToWatch(appName: String): WristPushResult {
        refreshSystemBridges()
        CadrinNotificationBridgeService.syncActiveNotifications()
        val isWa = appName.equals("WhatsApp", ignoreCase = true)
        val linkTag = if (isWa) "wa_linked" else "tg_linked"
        val nFlag = if (_notificationAccessGranted.value) 1 else 0
        val linkFrame = """{"t":"$linkTag","n":$nFlag}""".toByteArray(Charsets.UTF_8)

        var last: WristPushResult = watchLinkManager.sendWatchAppFramesResult(listOf(linkFrame))
        val frames = buildThreadFrames(appName)
        for (frame in frames) {
            delay(60L)
            last = watchLinkManager.sendWatchAppFramesResult(listOf(frame))
        }
        return last
    }

    private suspend fun pushThreadsForApp(appName: String) {
        val frames = buildThreadFrames(appName)
        for (frame in frames) {
            watchLinkManager.sendWatchAppFrames(listOf(frame))
            delay(60L)
        }
    }

    private fun buildThreadFrames(appName: String): List<ByteArray> {
        val isWa = appName.equals("WhatsApp", ignoreCase = true)
        val filtered = _quickReplyThreads.value.filter { thread ->
            val lbl = thread.appLabel.lowercase()
            if (isWa) lbl.startsWith("whatsapp") || lbl.startsWith("wa")
            else lbl.startsWith("telegram") || lbl.startsWith("tg")
        }.take(5)
        // Send oldest-to-newest so index 0 on watch is the newest chat
        return filtered.asReversed().map { thread ->
            encodeMsgFrame(thread.appLabel, thread.sender, thread.messagePreview)
        }
    }

    internal fun onLiveNavUpdated(state: NavTurnState) {
        _navState.value = state
        scope.launch {
            watchLinkManager.sendWatchAppFrames(listOf(NavNotificationParser.encodeWatchFrame(state)))
        }
    }

    internal fun onLiveNavCleared() {
        _navState.value = NavTurnState()
        scope.launch {
            watchLinkManager.sendWatchAppFrames(listOf("""{"t":"nav_clear"}""".toByteArray(Charsets.UTF_8)))
        }
    }

    internal fun onQuickReplyPosted(
        thread: QuickReplyThread,
        remoteInput: RemoteInput?,
        replyIntent: PendingIntent?,
        pushToWatch: Boolean = true,
    ) {
        if (remoteInput != null && replyIntent != null) {
            volatileReplyActions[thread.key] = InlineReplyHandle(remoteInput, replyIntent)
        } else {
            volatileReplyActions.remove(thread.key)
        }
        val updated = _quickReplyThreads.value
            .filterNot { it.key == thread.key }
            .plus(thread)
            .sortedByDescending { it.timestampEpochMs }
            .take(10)
        _quickReplyThreads.value = updated

        if (pushToWatch) {
            scope.launch {
                watchLinkManager.sendWatchAppFrames(
                    listOf(encodeMsgFrame(thread.appLabel, thread.sender, thread.messagePreview)),
                )
            }
        }
    }

    internal fun onQuickReplyRemoved(key: String) {
        volatileReplyActions.remove(key)
        _quickReplyThreads.value = _quickReplyThreads.value.filterNot { it.key == key }
    }

    suspend fun simulateAndPushNavTurn(): WristPushResult {
        val samples = listOf(
            NavTurnState(
                active = true,
                maneuver = NavManeuver.RIGHT,
                instruction = "Turn right on High St.",
                distanceLabel = "250 M",
                etaLabel = "9 min",
                remainingDistanceLabel = "1.4 km",
                sourceApp = "Maps Preview",
                updatedEpochMs = System.currentTimeMillis(),
            ),
            NavTurnState(
                active = true,
                maneuver = NavManeuver.SLIGHT_LEFT,
                instruction = "Keep left toward Embarcadero",
                distanceLabel = "650 M",
                etaLabel = "5 min",
                sourceApp = "Maps Preview",
                updatedEpochMs = System.currentTimeMillis(),
            ),
            NavTurnState(
                active = true,
                maneuver = NavManeuver.ARRIVE,
                instruction = "Destination on your right",
                distanceLabel = "40 M",
                etaLabel = "1 min",
                sourceApp = "Maps Preview",
                updatedEpochMs = System.currentTimeMillis(),
            ),
        )
        val next = samples[navDemoStep % samples.size]
        navDemoStep++
        _navState.value = next
        return watchLinkManager.sendWatchAppFramesResult(listOf(NavNotificationParser.encodeWatchFrame(next)))
    }

    suspend fun sendQuickReply(
        threadKey: String?,
        replyText: String,
        targetAppLabel: String? = null,
    ): String {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) return "Reply cannot be empty."

        val appField = targetAppLabel?.take(12)?.replace("\"", "'")?.let { """"a":"$it",""" }.orEmpty()
        val handle = threadKey?.let { volatileReplyActions[it] }
        if (handle != null) {
            val sent = runCatching {
                val fillIn = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(handle.remoteInput.resultKey, cleanReply)
                }
                RemoteInput.addResultsToIntent(arrayOf(handle.remoteInput), fillIn, bundle)
                handle.pendingIntent.send(context, 0, fillIn)
                true
            }.getOrDefault(false)

            if (sent) {
                val frame = """{"t":"msg_ack",${appField}"ok":1,"r":"${cleanReply.take(32).replace("\"", "'")}"}"""
                    .toByteArray(Charsets.UTF_8)
                watchLinkManager.sendWatchAppFramesResult(listOf(frame))
                return "Sent via inline reply"
            }
            return "Reply handle expired — waiting for a fresh notification."
        }

        val frame = """{"t":"msg_preset",${appField}"r":"${cleanReply.take(40).replace("\"", "'")}"}"""
            .toByteArray(Charsets.UTF_8)
        return when (val result = watchLinkManager.sendWatchAppFramesResult(listOf(frame))) {
            is WristPushResult.Delivered -> "Preset synced to watch"
            WristPushResult.NoActiveWatchApp -> "Watch linked — open ${targetAppLabel ?: "the app"} on your wrist"
            WristPushResult.NotConnected -> "Saved — link your watch to sync"
            is WristPushResult.Failed -> "Sync failed: ${result.reason}"
        }
    }

    suspend fun mediaPlayPause(): MediaDeckState {
        val state = mediaBridge.togglePlayPause()
        _mediaState.value = state
        return state
    }

    suspend fun mediaNext(): MediaDeckState {
        val state = mediaBridge.nextTrack()
        _mediaState.value = state
        return state
    }

    suspend fun mediaPrevious(): MediaDeckState {
        val state = mediaBridge.previousTrack()
        _mediaState.value = state
        return state
    }

    suspend fun mediaAdjustVolume(increase: Boolean): MediaDeckState {
        val state = mediaBridge.adjustVolume(increase)
        _mediaState.value = state
        return state
    }

    suspend fun fetchLiveWeather(city: WeatherCityPreset): Result<WeatherSnapshot> {
        _isFetchingWeather.value = true
        val result = weatherClient.fetchCurrent(city)
        _isFetchingWeather.value = false
        result.onSuccess { snapshot ->
            _weatherState.value = snapshot
            watchLinkManager.sendWatchAppFrames(listOf(WeatherParser.encodeWatchFrame(snapshot)))
        }
        return result
    }

    suspend fun pushCurrentWeatherToWatch(): WristPushResult {
        val snapshot = _weatherState.value
        return watchLinkManager.sendWatchAppFramesResult(listOf(WeatherParser.encodeWatchFrame(snapshot)))
    }

    fun selectOfflineCityPreview(city: WeatherCityPreset) {
        if (!_weatherState.value.isLive || _weatherState.value.locationCode != city.shortCode) {
            _weatherState.value = defaultSnapshot(city)
        }
    }

    private fun encodeMsgFrame(appLabel: String, sender: String, body: String): ByteArray {
        val app = appLabel.take(10).replace("\"", "'")
        val cleanSender = sender.take(20).replace("\"", "'")
        var preview = body.take(64).replace("\"", "'").replace("\n", " ")
        while (true) {
            val json = """{"t":"msg","a":"$app","s":"$cleanSender","b":"$preview"}"""
            val bytes = json.toByteArray(Charsets.UTF_8)
            if (bytes.size <= 128 || preview.isEmpty()) return bytes
            preview = preview.dropLast(4)
        }
    }

    private fun extractJsonStr(json: String, key: String): String? {
        val m = Regex(""""$key"\s*:\s*"([^"]*)"""").find(json)
        return m?.groupValues?.getOrNull(1)
    }

    private fun checkNotificationAccess(): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        return enabled.contains(context.packageName)
    }

    private fun defaultSnapshot(city: WeatherCityPreset): WeatherSnapshot = WeatherSnapshot(
        locationName = city.name,
        locationCode = city.shortCode,
        tempC = 21,
        feelsLikeC = 20,
        conditionLabel = "CLEAR",
        precipChancePct = 10,
        windKmh = 14,
        wmoCode = 0,
        updatedEpochMs = 0L,
        isLive = false,
    )

    private data class InlineReplyHandle(
        val remoteInput: RemoteInput,
        val pendingIntent: PendingIntent,
    )
}
