package dev.cadrin.core.ble

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cadrin.core.protocol.PhoneBatteryProvider
import dev.cadrin.core.protocol.WatchRpcHandler
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchRpcBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val handler = WatchRpcHandler(
        storageRoot = File(context.noBackupFilesDir, "cadrin_watch_rpc_storage"),
        batteryProvider = object : PhoneBatteryProvider {
            override fun readBattery(): Pair<Int, Boolean>? {
                val bm = context.getSystemService(BatteryManager::class.java)
                val statusIntent = runCatching {
                    context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                }.getOrNull()

                val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    ?.takeIf { it in 0..100 }
                    ?: statusIntent?.let { intent ->
                        val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                        if (raw >= 0 && scale > 0) ((raw * 100f) / scale).toInt().coerceIn(0, 100) else null
                    }
                    ?: return null

                val plugged = statusIntent?.let { intent ->
                    intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                } ?: false
                return level to plugged
            }
        },
    )

    fun isRpcRequest(payload: ByteArray): Boolean = handler.isRpcRequest(payload)

    fun handle(packageName: String, payload: ByteArray): List<ByteArray> =
        handler.handle(packageName, payload)
}
