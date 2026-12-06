package dev.cadrin.core.ble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.cadrin.core.model.ConnectionState
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Play-compliant Foreground Service (type: connectedDevice) maintaining the persistent BLE link.
 * Only started after BLUETOOTH_CONNECT is granted and a real watch connection is active.
 */
@AndroidEntryPoint
class WatchLinkService : Service() {

    @Inject lateinit var linkManager: WatchLinkManager
    @Inject lateinit var permissionHelper: BluetoothPermissionHelper

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !permissionHelper.hasConnectPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val initialText = formatNotificationText(linkManager.connectionState.value)
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(initialText),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else {
                    0
                },
            )
            true
        }.getOrDefault(false)

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        serviceScope.launch {
            linkManager.connectionState.collectLatest { state ->
                when (state) {
                    is ConnectionState.Disconnected -> stopSelf()
                    is ConnectionState.Connected -> if (state.isDemoMode) {
                        stopSelf()
                    } else {
                        updateNotification(formatNotificationText(state))
                    }
                    else -> updateNotification(formatNotificationText(state))
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.ble_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.ble_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let {
            android.app.PendingIntent.getActivity(
                this,
                0,
                it,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.ble_channel_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun formatNotificationText(state: ConnectionState): String = when (state) {
        is ConnectionState.Connected -> getString(R.string.ble_notif_connected, state.watch.displayName)
        is ConnectionState.Reconnecting -> getString(R.string.ble_notif_reconnecting, state.watchName)
        is ConnectionState.Connecting -> getString(R.string.ble_notif_connecting, state.watchName)
        is ConnectionState.Handshaking -> getString(R.string.ble_notif_connecting, state.watchName)
        else -> getString(R.string.ble_notif_idle)
    }

    companion object {
        private const val CHANNEL_ID = "cadrin_watch_link"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "dev.cadrin.core.ble.STOP"

        fun start(context: Context) {
            val intent = Intent(context, WatchLinkService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WatchLinkService::class.java).apply { action = ACTION_STOP }
            runCatching { context.stopService(intent) }
        }
    }
}
