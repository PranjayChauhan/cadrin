package dev.cadrin.feature.essentials

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.cadrin.core.model.QuickReplyThread
import java.lang.ref.WeakReference

/**
 * Opt-in NotificationListenerService bridging Google Maps turn-by-turn cues
 * and WhatsApp/Telegram inline RemoteInput actions to the paired watch.
 */
class CadrinNotificationBridgeService : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface EssentialsEntryPoint {
        fun essentialsBus(): EssentialsBus
    }

    private val bus: EssentialsBus by lazy {
        EntryPointAccessors.fromApplication(applicationContext, EssentialsEntryPoint::class.java)
            .essentialsBus()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = WeakReference(this)
        bus.refreshSystemBridges()
        syncCurrentNotifications()
    }

    override fun onListenerDisconnected() {
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        super.onListenerDisconnected()
    }

    private fun syncCurrentNotifications() {
        runCatching { activeNotifications?.forEach { handlePosted(it, pushImmediately = false) } }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handlePosted(sbn, pushImmediately = true)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        when (sbn.packageName) {
            NavNotificationParser.GOOGLE_MAPS_PACKAGE -> bus.onLiveNavCleared()
            in MESSAGING_APPS -> bus.onQuickReplyRemoved(sbn.key)
        }
    }

    private fun handlePosted(sbn: StatusBarNotification, pushImmediately: Boolean = true) {
        val pkg = sbn.packageName ?: return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        when (pkg) {
            NavNotificationParser.GOOGLE_MAPS_PACKAGE -> {
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
                val parsed = NavNotificationParser.parse(title, text, subText, sbn.postTime)
                if (parsed != null) {
                    bus.onLiveNavUpdated(parsed)
                }
            }

            in MESSAGING_APPS -> {
                val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
                    ?: return
                val rawBody = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
                    .orEmpty()
                if (rawBody.isEmpty()) return

                val replyAction = notification.actions
                    ?.firstOrNull { action -> !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null }
                val remoteInput = replyAction?.remoteInputs?.firstOrNull()

                val thread = QuickReplyThread(
                    key = sbn.key,
                    appLabel = MESSAGING_APPS[pkg] ?: "Chat",
                    sender = sender.take(32),
                    messagePreview = rawBody.take(110),
                    timestampEpochMs = sbn.postTime,
                    canReplyInline = remoteInput != null && replyAction.actionIntent != null,
                )
                bus.onQuickReplyPosted(
                    thread = thread,
                    remoteInput = remoteInput,
                    replyIntent = replyAction?.actionIntent,
                    pushToWatch = pushImmediately,
                )
            }
        }
    }

    companion object {
        @Volatile
        private var activeInstance: WeakReference<CadrinNotificationBridgeService>? = null

        fun syncActiveNotifications() {
            activeInstance?.get()?.syncCurrentNotifications()
        }

        private val MESSAGING_APPS: Map<String, String> = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WA Business",
            "org.telegram.messenger" to "Telegram",
            "org.telegram.messenger.web" to "Telegram",
        )
    }
}
