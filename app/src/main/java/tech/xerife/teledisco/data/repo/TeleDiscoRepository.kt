package tech.xerife.teledisco.data.repo

import tech.xerife.teledisco.di.ApplicationScope
import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import tech.xerife.teledisco.data.db.ChunkDao
import tech.xerife.teledisco.data.db.FileEntryDao
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.FileState
import tech.xerife.teledisco.data.db.FolderDao
import tech.xerife.teledisco.data.db.TeleDiscoDatabase
import tech.xerife.teledisco.data.db.TransferDao
import tech.xerife.teledisco.data.db.TransferState
import tech.xerife.teledisco.data.db.VirtualFolderEntity
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.engine.CacheManager
import tech.xerife.teledisco.engine.TransferBus
import tech.xerife.teledisco.engine.TransferEngine
import tech.xerife.teledisco.security.EncryptedCredentialsStore
import tech.xerife.teledisco.tdlib.AuthState
import tech.xerife.teledisco.tdlib.MessageKind
import tech.xerife.teledisco.tdlib.ParsedMessage
import tech.xerife.teledisco.tdlib.TdException
import tech.xerife.teledisco.tdlib.TdLibClientManager
import tech.xerife.teledisco.tdlib.asRef
import tech.xerife.teledisco.tdlib.parseMessage
import tech.xerife.teledisco.util.FileType
import tech.xerife.teledisco.util.Formatters
import tech.xerife.teledisco.util.MimeTypes
import tech.xerife.teledisco.work.WorkScheduler
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Facade over the whole TeleDisco drive: folders ↔ Telegram channels mapping,
 * the file index, Telegram→Room sync, thumbnails, cache policy and session wipe.
 */
@Singleton
class TeleDiscoRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tdManager: TdLibClientManager,
    private val database: TeleDiscoDatabase,
    private val cacheManager: CacheManager,
    private val transferBus: TransferBus,
    private val engine: TransferEngine,
    private val settingsRepository: SettingsRepository,
    private val credentialsStore: EncryptedCredentialsStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    private val folderDao: FolderDao = database.folderDao()
    private val fileDao: FileEntryDao = database.fileEntryDao()
    private val chunkDao: ChunkDao = database.chunkDao()
    private val transferDao: TransferDao = database.transferDao()

    // ------------------------------------------------------------- observables

    fun observeFolders(): Flow<List<VirtualFolderEntity>> = folderDao.observeAll()
    fun observeFiles(folderId: Long): Flow<List<FileEntryEntity>> = fileDao.observeByFolder(folderId)
    fun observeAllFiles(): Flow<List<FileEntryEntity>> = fileDao.observeAll()
    fun observeRecentFiles(limit: Int = 10): Flow<List<FileEntryEntity>> = fileDao.observeRecent(limit)
    fun observeFileCount(): Flow<Int> = fileDao.observeCount()
    fun observeFolderCount(): Flow<Int> = folderDao.observeCount()
    fun observeTotalBytes(): Flow<Long> = fileDao.observeTotalBytes()

    // ------------------------------------------------------------- lifecycle

    /** Prepares the drive: root folder (Saved Messages) + stale transfer cleanup. */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        ensureRootFolder()
        transferDao.getActive().forEach { stale ->
            transferDao.setState(stale.id, TransferState.CANCELED, System.currentTimeMillis())
        }
        reschedulePeriodicSync()
    }

    /**
     * Runs whenever Telegram reports an authorized session. The root folder maps to the
     * signed-in user's Saved Messages chat, so it can only be created after login.
     */
    suspend fun onAuthorized() = withContext(Dispatchers.IO) {
        ensureRootFolder()
    }

    private suspend fun ensureRootFolder() {
        if (folderDao.getRoot() != null) return
        // Needs the signed-in user's id; without an authorized session this is skipped and
        // retried from onAuthorized() once login completes.
        if (tdManager.authState.value !is AuthState.Ready) return
        val meId = tdManager.getMeId()
        val existing = folderDao.getAll().firstOrNull { it.chatId == meId }
        if (existing == null) {
            folderDao.insert(
                VirtualFolderEntity(name = ROOT_FOLDER_NAME, chatId = meId, isRoot = true),
            )
        }
    }

    // ---------------------------------------------------------------- folders

    /** Creates a virtual folder backed by a brand-new private Telegram channel. */
    suspend fun createFolder(name: String): VirtualFolderEntity = withContext(Dispatchers.IO) {
        ensureRootFolder()
        val chat = tdManager.createPrivateChannel(
            title = name,
            description = "Xerife TeleDisco — مجلد افتراضي يُخزَّن في حسابك",
        )
        val entity = VirtualFolderEntity(name = name, chatId = chat.id)
        val insertedId = folderDao.insert(entity)
        if (insertedId != -1L) {
            entity.copy(id = insertedId)
        } else {
            folderDao.getAll().first { it.chatId == chat.id }
        }
    }

    suspend fun renameFolder(folderId: Long, newName: String) = withContext(Dispatchers.IO) {
        folderDao.rename(folderId, newName)
        val folder = folderDao.getById(folderId) ?: return@withContext
        runCatching { tdManager.sendAwait(TdApi.SetChatTitle(folder.chatId, newName)) }
    }

    /** Deletes a folder, its indexed files and their Telegram messages. */
    suspend fun deleteFolder(folderId: Long) = withContext(Dispatchers.IO) {
        val files = fileDao.observeByFolder(folderId).first()
        files.forEach { deleteFile(it.id) }
        val folder = folderDao.getById(folderId) ?: return@withContext
        if (!folder.isRoot) {
            runCatching { tdManager.sendAwait(TdApi.DeleteChat(folder.chatId)) }
        }
        folderDao.delete(folderId)
    }

    // ----------------------------------------------------------------- upload

    /**
     * Copies a SAF/picker content URI into the staging area, indexes it as
     * `PENDING_UPLOAD` and hands it to [UploadWorker] for the real upload.
     */
    suspend fun uploadFromUri(folderId: Long, uri: Uri, displayName: String): FileEntryEntity =
        withContext(Dispatchers.IO) {
            ensureRootFolder()
            val uploadsDir = File(context.filesDir, "uploads").apply { mkdirs() }
            val target = File(uploadsDir, "${UUID.randomUUID()}_${Formatters.sanitizeFileName(displayName)}")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            } ?: throw TdException(0, "تعذّر قراءة الملف المحدد")

            val mimeType = MimeTypes.normalize(context.contentResolver.getType(uri) ?: "", displayName)
            val now = System.currentTimeMillis()
            val entry = FileEntryEntity(
                folderId = folderId,
                displayName = Formatters.sanitizeFileName(displayName),
                mimeType = mimeType,
                sizeBytes = target.length(),
                sha256 = "",
                isChunked = false,
                chunkCount = 0,
                remoteChatId = 0L,
                remoteMessageId = 0L,
                remoteFileId = 0,
                manifestJson = null,
                state = FileState.PENDING_UPLOAD,
                cachedPath = target.absolutePath,
                thumbnailPath = null,
                addedAt = now,
                lastTouchedAt = now,
            )
            val insertedId = fileDao.insert(entry)
            val persisted = if (insertedId != -1L) entry.copy(id = insertedId) else entry
            WorkScheduler.enqueueUpload(context, persisted.id)
            persisted
        }

    // ---------------------------------------------------------- telegram sync

    /**
     * Scans every folder's private channel (including Saved Messages) with
     * TDLib history paging and indexes new files into Room. Returns the count
     * of newly indexed files.
     */
    suspend fun syncFromTelegram(): Int = withContext(Dispatchers.IO) {
        ensureRootFolder()
        var newFiles = 0
        val folders = folderDao.getAll()
        for (folder in folders) {
            var fromMessageId = 0L
            repeat(SYNC_PAGE_COUNT) {
                val messages = tdManager.getChatHistory(
                    chatId = folder.chatId,
                    fromMessageId = fromMessageId,
                    limit = SYNC_PAGE_SIZE,
                )
                if (messages.isEmpty()) return@repeat
                for (message in messages) {
                    fromMessageId = message.id
                    if (fileDao.existsForMessage(folder.chatId, message.id)) continue
                    val parsed = parseMessage(message)
                    if (parsed.kind == MessageKind.OTHER || parsed.kind == MessageKind.MANIFEST) continue
                    if (indexParsedMessage(parsed, folder.id, folder.chatId)) newFiles += 1
                }
                if (messages.size < SYNC_PAGE_SIZE) return@repeat
            }
        }
        prefetchThumbnails()
        newFiles
    }

    /** Inserts a parsed Telegram message into the index; returns true when new. */
    suspend fun indexParsedMessage(parsed: ParsedMessage, folderId: Long, chatId: Long): Boolean =
        withContext(Dispatchers.IO) {
            val fileRef = parsed.fileRef ?: return@withContext false
            if (fileDao.existsForMessage(chatId, parsed.messageId)) return@withContext false
            val mimeType = MimeTypes.normalize(parsed.mimeType, parsed.displayName)
            val now = System.currentTimeMillis()
            val insertedId = fileDao.insert(
                FileEntryEntity(
                    folderId = folderId,
                    displayName = Formatters.sanitizeFileName(parsed.displayName),
                    mimeType = mimeType,
                    sizeBytes = parsed.sizeBytes,
                    sha256 = "",
                    isChunked = false,
                    chunkCount = 1,
                    remoteChatId = chatId,
                    remoteMessageId = parsed.messageId,
                    remoteFileId = fileRef.fileId,
                    manifestJson = null,
                    state = FileState.INDEXED,
                    cachedPath = fileRef.localPath,
                    thumbnailPath = null,
                    addedAt = now,
                    lastTouchedAt = now,
                ),
            )
            insertedId != -1L
        }

    /** Listens to live Telegram messages and indexes files arriving in folders. */
    fun startLiveMessageIndexing() {
        applicationScope.launch {
            tdManager.newMessages.collect { message ->
                runCatching {
                    val folder = folderDao.getAll().firstOrNull { it.chatId == message.chatId } ?: return@collect
                    val parsed = parseMessage(message)
                    if (parsed.kind == MessageKind.OTHER || parsed.kind == MessageKind.MANIFEST) return@collect
                    if (!fileDao.existsForMessage(message.chatId, message.id)) {
                        if (indexParsedMessage(parsed, folder.id, message.chatId)) {
                            prefetchThumbnailFor(folder.id)
                        }
                    }
                }.onFailure { Log.w(TAG, "Live indexing failed", it) }
            }
        }
    }

    /** Downloads small thumbnails for the most recent un-thumbnailed entries. */
    private suspend fun prefetchThumbnails() {
        val candidates = fileDao.observeAll().first().asReversed()
            .filter { it.thumbnailPath == null && it.state == FileState.INDEXED }
            .take(THUMBNAIL_BATCH)
        for (entry in candidates) {
            runCatching { downloadThumbnail(entry) }
        }
    }

    private suspend fun prefetchThumbnailFor(folderId: Long) {
        val candidate = fileDao.observeByFolder(folderId).first()
            .firstOrNull { it.thumbnailPath == null } ?: return
        runCatching { downloadThumbnail(candidate) }
    }

    /** Fetches the small preview of a message into the thumbnail cache. */
    suspend fun downloadThumbnail(entry: FileEntryEntity): String? = withContext(Dispatchers.IO) {
        if (entry.remoteChatId == 0L || entry.remoteMessageId == 0L) return@withContext null
        val message = tdManager.getMessage(entry.remoteChatId, entry.remoteMessageId)
        val thumbFile: TdApi.File? = when (val content = message.content) {
            is TdApi.MessageDocument -> content.document.thumbnail?.file
            is TdApi.MessagePhoto -> content.photo.sizes.minByOrNull { it.width * it.height }?.photo
            is TdApi.MessageVideo -> content.video.thumbnail?.file
            is TdApi.MessageAudio -> content.audio.albumCoverThumbnail?.file
            else -> null
        }
        val fileId = thumbFile?.id ?: return@withContext null
        tdManager.sendAwait(TdApi.DownloadFile(fileId, 1, 0L, 0L, false))
        val completed = tdManager.awaitFullDownload(fileId, thumbFile.asRef().sizeBytes, 30_000L)
            ?: return@withContext null
        val destination = cacheManager.allocateThumbnailFile("thumb_${entry.id}.jpg")
        File(completed.local.path).copyTo(destination, overwrite = true)
        fileDao.setThumbnailPath(entry.id, destination.absolutePath)
        destination.absolutePath
    }

    // ----------------------------------------------------------- file actions

    suspend fun renameFile(fileEntryId: Long, newName: String) = withContext(Dispatchers.IO) {
        fileDao.rename(fileEntryId, Formatters.sanitizeFileName(newName))
    }

    /** Moving a file only rewrites the index — nothing is re-uploaded. */
    suspend fun moveFile(fileEntryId: Long, targetFolderId: Long) = withContext(Dispatchers.IO) {
        fileDao.moveToFolder(fileEntryId, targetFolderId)
    }

    suspend fun deleteFile(fileEntryId: Long) = withContext(Dispatchers.IO) {
        val entry = fileDao.getById(fileEntryId) ?: return@withContext
        val chunkMessages = chunkDao.getForFile(entry.id).map { it.remoteMessageId }
        val messageIds = (chunkMessages + entry.remoteMessageId).filter { it > 0 }
        runCatching {
            tdManager.deleteMessages(entry.remoteChatId, messageIds, revoke = true)
        }.onFailure { Log.w(TAG, "Telegram delete failed (kept locally silent)", it) }
        chunkDao.deleteForFile(entry.id)
        fileDao.delete(entry.id)
        entry.cachedPath?.let { cached -> File(cached).delete() }
    }

    // ------------------------------------------------------------------ cache

    suspend fun cacheUsageBytes(): Long = cacheManager.currentUsageBytes()

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        cacheManager.clearAll()
        fileDao.observeAll().first().forEach { entry ->
            fileDao.setCachedPath(entry.id, null)
        }
    }

    // ---------------------------------------------------------------- session

    /** Logs out, wipes encrypted credentials, the local index and cache. */
    suspend fun wipeSession() = withContext(Dispatchers.IO) {
        runCatching { tdManager.logOut() }
        credentialsStore.wipeAll()
        database.clearAllTables()
        cacheManager.clearAll()
        File(context.filesDir, "uploads").deleteRecursively()
        transferBus.reset()
        WorkScheduler.cancelPeriodicSync(context)
    }

    // ------------------------------------------------------------ work helpers

    suspend fun syncNow() {
        val settings = settingsRepository.settings.first()
        WorkScheduler.enqueueSyncNow(context, settings.wifiOnly)
    }

    suspend fun reschedulePeriodicSync() {
        val settings = settingsRepository.settings.first()
        WorkScheduler.schedulePeriodicSync(context, settings.syncInterval, settings.wifiOnly)
    }

    companion object {
        private const val TAG = "TeleDiscoRepository"
        const val ROOT_FOLDER_NAME = "الرسائل المحفوظة"
        private const val SYNC_PAGE_SIZE = 50
        private const val SYNC_PAGE_COUNT = 3
        private const val THUMBNAIL_BATCH = 24
    }
}
