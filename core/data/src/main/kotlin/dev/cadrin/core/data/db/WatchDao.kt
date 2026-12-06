package dev.cadrin.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchDao {
    @Query("SELECT * FROM paired_watches ORDER BY lastConnectedEpochMs DESC")
    fun observePairedWatches(): Flow<List<PairedWatchEntity>>

    @Query("SELECT * FROM paired_watches WHERE idHash = :idHash LIMIT 1")
    suspend fun findByIdHash(idHash: String): PairedWatchEntity?

    @Query("SELECT * FROM paired_watches ORDER BY lastConnectedEpochMs DESC LIMIT 1")
    suspend fun findMostRecent(): PairedWatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatch(entity: PairedWatchEntity)

    @Query("DELETE FROM paired_watches WHERE idHash = :idHash")
    suspend fun deleteWatch(idHash: String)

    @Insert
    suspend fun insertEvent(event: ConnectionEventEntity)

    @Query("SELECT * FROM connection_events ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecentEvents(limit: Int = 20): Flow<List<ConnectionEventEntity>>

    @Query("DELETE FROM connection_events WHERE id NOT IN (SELECT id FROM connection_events ORDER BY timestampEpochMs DESC LIMIT 100)")
    suspend fun pruneOldEvents()
}
