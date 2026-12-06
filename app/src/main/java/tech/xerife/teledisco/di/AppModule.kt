package tech.xerife.teledisco.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tech.xerife.teledisco.data.db.ChunkDao
import tech.xerife.teledisco.data.db.FileEntryDao
import tech.xerife.teledisco.data.db.FolderDao
import tech.xerife.teledisco.data.db.TeleDiscoDatabase
import tech.xerife.teledisco.data.db.TransferDao
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.engine.CacheManager
import tech.xerife.teledisco.engine.TransferEngine
import javax.inject.Qualifier
import javax.inject.Singleton

/** Qualifier for the application-lifetime coroutine scope. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/**
 * Application-wide singletons: Room database, JSON mapper and the coroutine
 * scope used for fire-and-forget background work. Everything else uses
 * constructor injection.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): TeleDiscoDatabase =
        Room.databaseBuilder(context, TeleDiscoDatabase::class.java, TeleDiscoDatabase.NAME)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideFolderDao(database: TeleDiscoDatabase): FolderDao = database.folderDao()

    @Provides
    fun provideFileEntryDao(database: TeleDiscoDatabase): FileEntryDao = database.fileEntryDao()

    @Provides
    fun provideChunkDao(database: TeleDiscoDatabase): ChunkDao = database.chunkDao()

    @Provides
    fun provideTransferDao(database: TeleDiscoDatabase): TransferDao = database.transferDao()
}

/**
 * Hilt entry point used by the system-instantiated [tech.xerife.teledisco.storage.TeleDiscoDocumentsProvider],
 * which cannot receive constructor injection.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TeleDiscoProviderEntryPoint {
    fun repository(): TeleDiscoRepository
    fun transferEngine(): TransferEngine
    fun cacheManager(): CacheManager
    fun settingsRepository(): SettingsRepository
}
