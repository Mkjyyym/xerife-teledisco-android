package tech.xerife.teledisco.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** File indexing states used across the app. */
object FileState {
    const val PENDING_UPLOAD = "PENDING_UPLOAD" // local temp file, not yet sent
    const val UPLOADING = "UPLOADING"
    const val INDEXED = "INDEXED" // lives on Telegram, ready to use
    const val SYNCING = "SYNCING"
    const val FAILED = "FAILED"
}

/** Transfer states mirrored by [tech.xerife.teledisco.engine.TransferBus]. */
object TransferState {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELED = "CANCELED"
}

/**
 * A virtual folder. Every non-root folder maps 1:1 to a private Telegram channel
 * (created automatically), mirroring the original Xerife TeleDisco concept.
 */
@Entity(tableName = "virtual_folders", indices = [Index(value = ["chatId"], unique = true)])
data class VirtualFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val chatId: Long,
    val isRoot: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
)

/**
 * A single logical file. Large files are split by [tech.xerife.teledisco.engine.ChunkManager];
 * for chunked files [remoteMessageId] points at the manifest message and
 * [manifestJson] holds the structured manifest so it never needs re-downloading.
 */
@Entity(
    tableName = "file_entries",
    indices = [Index("folderId"), Index(value = ["remoteChatId", "remoteMessageId"])],
)
data class FileEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val folderId: Long,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val isChunked: Boolean,
    val chunkCount: Int,
    val remoteChatId: Long,
    val remoteMessageId: Long,
    val remoteFileId: Int,
    val manifestJson: String?,
    val state: String,
    val cachedPath: String?,
    val thumbnailPath: String?,
    val addedAt: Long,
    val lastTouchedAt: Long,
)

/** One uploaded part of a chunked file (empty table for single-file entries). */
@Entity(tableName = "chunks", indices = [Index("fileEntryId")])
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fileEntryId: Long,
    val index: Int,
    val sizeBytes: Long,
    val sha256: String,
    val remoteMessageId: Long,
    val remoteFileId: Int,
)

/** Persisted transfer record; live progress lives in [TransferBus]. */
@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val fileEntryId: Long?,
    val displayName: String,
    val folderName: String,
    val totalBytes: Long,
    val chunkCount: Int,
    val state: String,
    val startedAt: Long,
    val updatedAt: Long,
)
