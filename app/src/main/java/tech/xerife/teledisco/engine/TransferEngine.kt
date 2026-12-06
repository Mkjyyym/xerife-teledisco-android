package tech.xerife.teledisco.engine

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import tech.xerife.teledisco.data.db.ChunkDao
import tech.xerife.teledisco.data.db.ChunkEntity
import tech.xerife.teledisco.data.db.FileEntryDao
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.FileState
import tech.xerife.teledisco.data.db.FolderDao
import tech.xerife.teledisco.data.db.TransferDao
import tech.xerife.teledisco.data.db.TransferEntity
import tech.xerife.teledisco.data.db.TransferState
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.tdlib.MANIFEST_FILE_NAME
import tech.xerife.teledisco.tdlib.TdException
import tech.xerife.teledisco.tdlib.TdLibClientManager
import tech.xerife.teledisco.tdlib.asRef
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Executes uploads and downloads: chunking, manifest management, checksum
 * verification, LRU caching, live progress on [TransferBus] and pause/resume/
 * cancel control. Every transfer is mirrored into the Room `transfers` table.
 */
@Singleton
class TransferEngine @Inject constructor(
    private val tdManager: TdLibClientManager,
    private val fileEntryDao: FileEntryDao,
    private val folderDao: FolderDao,
    private val chunkDao: ChunkDao,
    private val transferDao: TransferDao,
    private val cacheManager: CacheManager,
    private val transferBus: TransferBus,
    private val settingsRepository: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // -------------------------------------------------------------- upload

    /**
     * Uploads the local file behind a `PENDING_UPLOAD` entry into its folder's
     * private channel, chunking above the threshold and appending a manifest.
     */
    suspend fun uploadFileEntry(fileEntryId: Long) = withContext(Dispatchers.IO) {
        val entry = fileEntryDao.getById(fileEntryId) ?: return@withContext
        if (entry.state == FileState.INDEXED) return@withContext
        val sourcePath = entry.cachedPath ?: run {
            fileEntryDao.setState(entry.id, FileState.FAILED)
            return@withContext
        }
        val folder = folderDao.getById(entry.folderId) ?: run {
            fileEntryDao.setState(entry.id, FileState.FAILED)
            return@withContext
        }
        val source = File(sourcePath)
        if (!source.exists()) {
            fileEntryDao.setState(entry.id, FileState.FAILED)
            return@withContext
        }
        val chatId = folder.chatId
        val sizeBytes = source.length()
        val fullSha256 = entry.sha256.ifBlank { ChunkManager.sha256(source) }
        val plans = ChunkManager.planChunks(sizeBytes)
        val isChunked = plans.size > 1
        val manifestChunks = plans.size + if (isChunked) 1 else 0

        val transferId = transferBus.begin(
            kind = TransferKind.UPLOAD,
            displayName = entry.displayName,
            folderName = folder.name,
            totalBytes = sizeBytes,
            chunkCount = plans.size,
        )
        val startedAt = System.currentTimeMillis()
        transferDao.upsert(
            TransferEntity(
                id = transferId,
                kind = TransferKind.UPLOAD.name,
                fileEntryId = entry.id,
                displayName = entry.displayName,
                folderName = folder.name,
                totalBytes = sizeBytes,
                chunkCount = manifestChunks,
                state = TransferState.RUNNING,
                startedAt = startedAt,
                updatedAt = startedAt,
            ),
        )
        fileEntryDao.setState(entry.id, FileState.UPLOADING)

        try {
            var bytesDone = 0L
            if (isChunked) {
                val uploadedChunks = mutableListOf<ChunkEntity>()
                for (plan in plans) {
                    transferBus.awaitWhilePaused(transferId)
                    val chunkFile = cacheManager.allocateStagingFile("chunk_${entry.id}_${plan.index}.part")
                    val chunkSha = ChunkManager.writeChunkFile(source, plan, chunkFile)
                    val progressJob = watchUploadProgress(transferId, bytesDone)
                    val message = try {
                        tdManager.sendMessageDocument(
                            chatId = chatId,
                            path = chunkFile.absolutePath,
                            caption = ChunkManager.chunkCaption(plan.index, plans.size),
                        )
                    } finally {
                        progressJob.cancelAndJoin()
                    }
                    val document = (message.content as TdApi.MessageDocument).document
                    uploadedChunks += ChunkEntity(
                        fileEntryId = entry.id,
                        index = plan.index,
                        sizeBytes = plan.sizeBytes,
                        sha256 = chunkSha,
                        remoteMessageId = message.id,
                        remoteFileId = document.document.id,
                    )
                    chunkDao.insertAll(listOf(uploadedChunks.last()))
                    chunkFile.delete()
                    bytesDone += plan.sizeBytes
                    transferBus.updateProgress(transferId, bytesDone, plan.index + 1)
                }

                transferBus.awaitWhilePaused(transferId)
                val manifest = ChunkManager.ChunkManifest(
                    magic = ChunkManager.MANIFEST_MAGIC,
                    fileName = entry.displayName,
                    mimeType = entry.mimeType,
                    sizeBytes = sizeBytes,
                    sha256 = fullSha256,
                    chunkSize = ChunkManager.CHUNK_SIZE_BYTES,
                    chunks = uploadedChunks.map {
                        ChunkManager.ChunkSpec(it.index, it.sizeBytes, it.sha256, it.messageId)
                    },
                )
                val manifestJson = ChunkManager.serializeManifest(manifest)
                val manifestFile = cacheManager.allocateStagingFile("manifest_${entry.id}.json")
                manifestFile.writeText(manifestJson)
                val manifestMessage = try {
                    tdManager.sendMessageDocument(
                        chatId = chatId,
                        path = manifestFile.absolutePath,
                        caption = "TeleDisco manifest • ${entry.displayName}",
                    )
                } finally {
                    manifestFile.delete()
                }
                transferBus.updateProgress(transferId, sizeBytes, plans.size + 1)

                fileEntryDao.update(
                    entry.copy(
                        state = FileState.INDEXED,
                        isChunked = true,
                        chunkCount = plans.size,
                        sizeBytes = sizeBytes,
                        sha256 = fullSha256,
                        remoteChatId = chatId,
                        remoteMessageId = manifestMessage.id,
                        remoteFileId = uploadedChunks.first().remoteFileId,
                        manifestJson = manifestJson,
                        cachedPath = null,
                        lastTouchedAt = System.currentTimeMillis(),
                    ),
                )
            } else {
                val progressJob = watchUploadProgress(transferId, 0L)
                val message = try {
                    tdManager.sendMessageDocument(
                        chatId = chatId,
                        path = source.absolutePath,
                        caption = entry.displayName,
                    )
                } finally {
                    progressJob.cancelAndJoin()
                }
                val document = (message.content as TdApi.MessageDocument).document
                transferBus.updateProgress(transferId, sizeBytes, 1)
                fileEntryDao.update(
                    entry.copy(
                        state = FileState.INDEXED,
                        isChunked = false,
                        chunkCount = 1,
                        sizeBytes = sizeBytes,
                        sha256 = fullSha256,
                        remoteChatId = chatId,
                        remoteMessageId = message.id,
                        remoteFileId = document.document.id,
                        manifestJson = null,
                        cachedPath = null,
                        lastTouchedAt = System.currentTimeMillis(),
                    ),
                )
            }
            source.delete()
            transferBus.complete(transferId)
            transferDao.setState(transferId, TransferState.COMPLETED, System.currentTimeMillis())
        } catch (canceled: TransferCanceledException) {
            transferBus.setState(transferId, TransferState.CANCELED)
            transferDao.setState(transferId, TransferState.CANCELED, System.currentTimeMillis())
            fileEntryDao.setState(entry.id, FileState.FAILED)
        } catch (tdError: TdException) {
            transferBus.fail(transferId)
            transferDao.setState(transferId, TransferState.FAILED, System.currentTimeMillis())
            fileEntryDao.setState(entry.id, FileState.FAILED)
            throw tdError
        } catch (other: Exception) {
            Log.e(TAG, "Upload failed for entry ${entry.id}", other)
            transferBus.fail(transferId)
            transferDao.setState(transferId, TransferState.FAILED, System.currentTimeMillis())
            fileEntryDao.setState(entry.id, FileState.FAILED)
            throw TdException(0, other.message ?: "فشل الرفع")
        }
    }

    /** Observes TDLib upload updates to smooth per-byte progress on the bus. */
    private fun watchUploadProgress(transferId: String, byteOffset: Long): Job = scope.launch {
        tdManager.fileUpdates.collect { files ->
            val uploading = files.values.firstOrNull { file ->
                file.remote.isUploadingActive && !file.remote.isUploadingCompleted
            }
            uploading?.let { file ->
                transferBus.updateProgress(transferId, byteOffset + file.remote.uploadedSize)
            }
        }
    }

    // ------------------------------------------------------------ download

    /**
     * Downloads (and reassembles + verifies, when chunked) the file into the LRU
     * cache, returning the local file ready for playback / export / provider reads.
     */
    suspend fun downloadToCache(fileEntryId: Long): File = withContext(Dispatchers.IO) {
        val entry = fileEntryDao.getById(fileEntryId)
            ?: throw TdException(0, "الملف غير موجود في الفهرس")
        entry.cachedPath?.let { cached ->
            val file = File(cached)
            if (file.exists() && file.length() == entry.sizeBytes) {
                cacheManager.touch(file)
                return@withContext file
            }
        }
        val folder = folderDao.getById(entry.folderId)
            ?: throw TdException(0, "المجلد غير موجود")

        val transferId = transferBus.begin(
            kind = TransferKind.DOWNLOAD,
            displayName = entry.displayName,
            folderName = folder.name,
            totalBytes = entry.sizeBytes,
            chunkCount = entry.chunkCount,
        )
        val now = System.currentTimeMillis()
        transferDao.upsert(
            TransferEntity(
                id = transferId,
                kind = TransferKind.DOWNLOAD.name,
                fileEntryId = entry.id,
                displayName = entry.displayName,
                folderName = folder.name,
                totalBytes = entry.sizeBytes,
                chunkCount = entry.chunkCount,
                state = TransferState.RUNNING,
                startedAt = now,
                updatedAt = now,
            ),
        )
        val destination = cacheManager.allocateCacheFile("${entry.id}_${entry.displayName}")

        try {
            if (!entry.isChunked) {
                val fileId = resolveMainFileId(entry)
                tdManager.sendAwait(TdApi.DownloadFile(fileId = fileId, priority = DOWNLOAD_PRIORITY, offset = 0, limit = 0))
                val file = tdManager.awaitFullDownload(fileId, entry.sizeBytes, DOWNLOAD_TIMEOUT_MS)
                    ?: throw TdException(0, "انتهت مهلة التنزيل من Telegram")
                File(file.local.path).copyTo(destination, overwrite = true)
                verifyChecksum(destination, entry.sha256)
                transferBus.updateProgress(transferId, entry.sizeBytes, 1)
            } else {
                val chunks = resolveChunks(entry)
                FileOutputStream(destination, true).use { output ->
                    var bytesDone = 0L
                    for (chunk in chunks) {
                        transferBus.awaitWhilePaused(transferId)
                        tdManager.sendAwait(
                            TdApi.DownloadFile(fileId = chunk.remoteFileId, priority = DOWNLOAD_PRIORITY, offset = 0, limit = 0),
                        )
                        val file = tdManager.awaitFullDownload(chunk.remoteFileId, chunk.sizeBytes, DOWNLOAD_TIMEOUT_MS)
                            ?: throw TdException(0, "انتهت مهلة تنزيل الجزء ${chunk.index + 1}")
                        verifyChecksum(File(file.local.path), chunk.sha256)
                        FileInputStream(file.local.path).use { input -> input.copyTo(output) }
                        bytesDone += chunk.sizeBytes
                        transferBus.updateProgress(transferId, min(bytesDone, entry.sizeBytes), chunk.index + 1)
                    }
                }
                verifyChecksum(destination, entry.sha256)
            }
            cacheManager.touch(destination)
            cacheManager.enforceLimit(settingsRepository.settings.first().cacheLimitBytes)
            fileEntryDao.setCachedPath(entry.id, destination.absolutePath)
            transferBus.complete(transferId)
            transferDao.setState(transferId, TransferState.COMPLETED, System.currentTimeMillis())
            destination
        } catch (canceled: TransferCanceledException) {
            destination.delete()
            transferBus.setState(transferId, TransferState.CANCELED)
            transferDao.setState(transferId, TransferState.CANCELED, System.currentTimeMillis())
            throw canceled
        } catch (tdError: TdException) {
            destination.delete()
            transferBus.fail(transferId)
            transferDao.setState(transferId, TransferState.FAILED, System.currentTimeMillis())
            throw tdError
        } catch (other: Exception) {
            destination.delete()
            transferBus.fail(transferId)
            transferDao.setState(transferId, TransferState.FAILED, System.currentTimeMillis())
            throw TdException(0, other.message ?: "فشل التنزيل")
        }
    }

    /** Exports a cached/downloaded copy of the file to an arbitrary destination. */
    suspend fun exportToFile(fileEntryId: Long, destination: File): File {
        val cached = downloadToCache(fileEntryId)
        cached.copyTo(destination, overwrite = true)
        return destination
    }

    // ------------------------------------------------------------ streaming

    /** Opens a seekable stream handle used by Media3 and the DocumentsProvider. */
    suspend fun openStreamHandle(fileEntryId: Long): StreamHandle = withContext(Dispatchers.IO) {
        val entry = fileEntryDao.getById(fileEntryId)
            ?: throw TdException(0, "الملف غير موجود في الفهرس")
        if (entry.isChunked) {
            val chunks = resolveChunks(entry)
            StreamHandle(
                engine = this@TransferEngine,
                sizeBytes = entry.sizeBytes,
                chunkStarts = chunks.map { it.offsetBytes },
                fileIds = chunks.map { it.remoteFileId },
                chunkSizes = chunks.map { it.sizeBytes },
            )
        } else {
            StreamHandle(
                engine = this@TransferEngine,
                sizeBytes = entry.sizeBytes,
                chunkStarts = listOf(0L),
                fileIds = listOf(resolveMainFileId(entry)),
                chunkSizes = listOf(entry.sizeBytes),
            )
        }
    }

    /** Blocking block read used by [StreamHandle] on loader threads. */
    internal suspend fun readRemoteBlock(fileId: Int, alignedOffset: Long, count: Long): ByteArray =
        tdManager.readFilePart(fileId, alignedOffset, count)

    // ------------------------------------------------------------ resolution

    private suspend fun resolveMainFileId(entry: FileEntryEntity): Int {
        entry.remoteFileId.takeIf { it > 0 }?.let { return it }
        val message = tdManager.getMessage(entry.remoteChatId, entry.remoteMessageId)
        val fileId = when (val content = message.content) {
            is TdApi.MessageDocument -> content.document.document.id
            is TdApi.MessagePhoto -> content.photo.sizes.maxOfOrNull { it.photo.id } ?: 0
            is TdApi.MessageVideo -> content.video.video.id
            is TdApi.MessageAudio -> content.audio.audio.id
            else -> 0
        }
        if (fileId > 0) {
            fileEntryDao.update(entry.copy(remoteFileId = fileId))
        }
        return fileId
    }

    private data class ResolvedChunk(
        val index: Int,
        val remoteFileId: Int,
        val sizeBytes: Long,
        val sha256: String,
        val remoteMessageId: Long,
        val offsetBytes: Long,
    )

    /** Returns every chunk with its resolved remote file id, persisting unknowns. */
    private suspend fun resolveChunks(entry: FileEntryEntity): List<ResolvedChunk> {
        val stored = chunkDao.getForFile(entry.id)
        val chunks: List<ChunkEntity> = if (stored.isNotEmpty()) {
            stored
        } else {
            val manifestJson = entry.manifestJson
                ?: throw TdException(0, "لا توجد قائمة أجزاء لهذا الملف")
            val manifest = ChunkManager.deserializeManifest(manifestJson)
            val rebuilt = manifest.chunks.map { spec ->
                val message = tdManager.getMessage(entry.remoteChatId, spec.messageId)
                val fileId = (message.content as? TdApi.MessageDocument)?.document?.document?.id ?: 0
                ChunkEntity(
                    fileEntryId = entry.id,
                    index = spec.index,
                    sizeBytes = spec.sizeBytes,
                    sha256 = spec.sha256,
                    remoteMessageId = spec.messageId,
                    remoteFileId = fileId,
                )
            }
            chunkDao.insertAll(rebuilt)
            rebuilt
        }
        val ordered = chunks.sortedBy { it.index }
        var offset = 0L
        return ordered.map { chunk ->
            val resolved = ResolvedChunk(
                index = chunk.index,
                remoteFileId = chunk.remoteFileId,
                sizeBytes = chunk.sizeBytes,
                sha256 = chunk.sha256,
                remoteMessageId = chunk.remoteMessageId,
                offsetBytes = offset,
            )
            offset += chunk.sizeBytes
            resolved
        }
    }

    private fun verifyChecksum(file: File, expected: String) {
        if (expected.isBlank()) return
        val actual = ChunkManager.sha256(file)
        check(actual.equals(expected, ignoreCase = true)) {
            "فشل التحقق من المجموع الاختباري: متوقع $expected، فعلي $actual"
        }
    }

    companion object {
        private const val TAG = "TransferEngine"
        private const val DOWNLOAD_PRIORITY = 16
        private const val DOWNLOAD_TIMEOUT_MS = 30L * 60L * 1000L
    }
}
