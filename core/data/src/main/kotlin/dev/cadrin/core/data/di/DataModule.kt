package dev.cadrin.core.data.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.cadrin.core.data.db.CadrinDatabase
import dev.cadrin.core.data.db.WatchDao
import dev.cadrin.core.data.prefs.CadrinPreferences
import dev.cadrin.core.data.security.KeyVault
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CadrinDatabase =
        Room.databaseBuilder(context, CadrinDatabase::class.java, "cadrin.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideWatchDao(database: CadrinDatabase): WatchDao = database.watchDao()

    @Provides
    @Singleton
    fun provideKeyVault(@ApplicationContext context: Context): KeyVault = KeyVault(context)

    @Provides
    @Singleton
    fun providePreferences(@ApplicationContext context: Context): CadrinPreferences = CadrinPreferences(context)
}
