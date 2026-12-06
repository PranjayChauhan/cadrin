package dev.cadrin.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PairedWatchEntity::class,
        ConnectionEventEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class CadrinDatabase : RoomDatabase() {
    abstract fun watchDao(): WatchDao
}
