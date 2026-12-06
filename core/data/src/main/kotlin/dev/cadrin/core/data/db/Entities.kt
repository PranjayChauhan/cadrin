package dev.cadrin.core.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchIdentity

@Entity(tableName = "paired_watches")
data class PairedWatchEntity(
    @PrimaryKey val idHash: String,
    val displayName: String,
    val hardwareModelName: String,
    val macAddress: String?,
    val isBonded: Boolean,
    val stubVersion: Long,
    val totalAppSlots: Int,
    val lastConnectedEpochMs: Long,
) {
    fun toIdentity(): WatchIdentity = WatchIdentity(
        idHash = idHash,
        displayName = displayName,
        hardwareModel = runCatching { WatchHardwareModel.valueOf(hardwareModelName) }
            .getOrDefault(WatchHardwareModel.UNKNOWN),
        macAddress = macAddress,
        isBonded = isBonded,
    )
}

@Entity(tableName = "connection_events")
data class ConnectionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val watchIdHash: String,
    val eventType: String,
    val detail: String,
    val timestampEpochMs: Long,
)
