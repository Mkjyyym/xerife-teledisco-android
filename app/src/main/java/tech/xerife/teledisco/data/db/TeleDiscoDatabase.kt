package tech.xerife.teledisco.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Room database of the TeleDisco virtual drive: folder ↔ channel mappings,
 * the file index, chunk manifests and persisted transfer records.
 */
@Database(
    entities = [
        VirtualFolderEntity::class,
        FileEntryEntity::class,
        ChunkEntity::class,
        TransferEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TeleDiscoDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun fileEntryDao(): FileEntryDao
    abstract fun chunkDao(): ChunkDao
    abstract fun transferDao(): TransferDao

    companion object {
        const val NAME = "xerife_teledisco.db"
    }
}
