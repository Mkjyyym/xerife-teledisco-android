package tech.xerife.teledisco.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM virtual_folders ORDER BY isRoot DESC, sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<VirtualFolderEntity>>

    @Query("SELECT * FROM virtual_folders ORDER BY isRoot DESC, sortOrder ASC, createdAt ASC")
    suspend fun getAll(): List<VirtualFolderEntity>

    @Query("SELECT * FROM virtual_folders WHERE id = :id")
    suspend fun getById(id: Long): VirtualFolderEntity?

    @Query("SELECT * FROM virtual_folders WHERE isRoot = 1 LIMIT 1")
    suspend fun getRoot(): VirtualFolderEntity?

    @Query("SELECT COUNT(*) FROM virtual_folders")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: VirtualFolderEntity): Long

    @Update
    suspend fun update(folder: VirtualFolderEntity)

    @Query("UPDATE virtual_folders SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM virtual_folders WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface FileEntryDao {
    @Query("SELECT * FROM file_entries WHERE folderId = :folderId ORDER BY addedAt DESC")
    fun observeByFolder(folderId: Long): Flow<List<FileEntryEntity>>

    @Query(
        "SELECT * FROM file_entries ORDER BY addedAt DESC LIMIT :limit",
    )
    fun observeRecent(limit: Int): Flow<List<FileEntryEntity>>

    @Query("SELECT * FROM file_entries ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FileEntryEntity>>

    @Query("SELECT * FROM file_entries WHERE id = :id")
    suspend fun getById(id: Long): FileEntryEntity?

    @Query("SELECT * FROM file_entries WHERE state = 'PENDING_UPLOAD'")
    suspend fun getPendingUploads(): List<FileEntryEntity>

    @Query("SELECT COUNT(*) FROM file_entries")
    fun observeCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM file_entries")
    fun observeTotalBytes(): Flow<Long>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM file_entries WHERE remoteChatId = :chatId AND remoteMessageId = :messageId)",
    )
    suspend fun existsForMessage(chatId: Long, messageId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: FileEntryEntity): Long

    @Update
    suspend fun update(entry: FileEntryEntity)

    @Query("UPDATE file_entries SET displayName = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE file_entries SET folderId = :folderId WHERE id = :id")
    suspend fun moveToFolder(id: Long, folderId: Long)

    @Query("UPDATE file_entries SET state = :state WHERE id = :id")
    suspend fun setState(id: Long, state: String)

    @Query("UPDATE file_entries SET thumbnailPath = :thumbPath WHERE id = :id")
    suspend fun setThumbnailPath(id: Long, thumbPath: String?)

    @Query("UPDATE file_entries SET cachedPath = :cachedPath WHERE id = :id")
    suspend fun setCachedPath(id: Long, cachedPath: String?)

    @Query("DELETE FROM file_entries WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM file_entries")
    suspend fun deleteAll()
}

@Dao
interface ChunkDao {
    @Query("SELECT * FROM chunks WHERE fileEntryId = :fileEntryId ORDER BY `index` ASC")
    suspend fun getForFile(fileEntryId: Long): List<ChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chunks: List<ChunkEntity>)

    @Query("DELETE FROM chunks WHERE fileEntryId = :fileEntryId")
    suspend fun deleteForFile(fileEntryId: Long)

    @Query("DELETE FROM chunks")
    suspend fun deleteAll()
}

@Dao
interface TransferDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transfer: TransferEntity)

    @Query("UPDATE transfers SET state = :state, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setState(id: String, state: String, updatedAt: Long)

    @Query("SELECT * FROM transfers WHERE state IN ('RUNNING', 'QUEUED', 'PAUSED') ORDER BY startedAt ASC")
    suspend fun getActive(): List<TransferEntity>

    @Query("DELETE FROM transfers WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM transfers WHERE state IN ('COMPLETED', 'FAILED', 'CANCELED')")
    suspend fun clearFinished()
}
