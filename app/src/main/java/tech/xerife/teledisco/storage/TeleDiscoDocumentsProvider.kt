package tech.xerife.teledisco.storage

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import tech.xerife.teledisco.R
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.FileState
import tech.xerife.teledisco.data.db.VirtualFolderEntity
import tech.xerife.teledisco.di.TeleDiscoProviderEntryPoint
import tech.xerife.teledisco.engine.TransferEngine
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import java.io.File
import java.io.FileNotFoundException

/**
 * The TeleDisco virtual drive for the Android Storage Access Framework.
 *
 * Registered with `android.content.action.DOCUMENTS_PROVIDER`, it exposes the
 * whole virtual drive inside the system Files app and third-party pickers:
 * root → virtual folders (each a private Telegram channel) → indexed files.
 *
 * - Reading a document transparently downloads (and reassembles chunked) files.
 * - Creating a document stages a local upload picked up by `UploadWorker`.
 * - Creating a directory creates a private Telegram channel.
 * docId scheme: `root` | `f:<folderId>` | `d:<fileEntryId>`.
 */
class TeleDiscoDocumentsProvider : DocumentsProvider() {

    override fun onCreate(): Boolean = true

    private val repository: TeleDiscoRepository by lazy {
        entryPoint().repository()
    }
    private val engine: TransferEngine by lazy {
        entryPoint().transferEngine()
    }

    private fun ctx(): Context = requireNotNull(context) { "DocumentsProvider is not attached" }

    private fun entryPoint(): TeleDiscoProviderEntryPoint = EntryPointAccessors.fromApplication(
        context!!.applicationContext,
        TeleDiscoProviderEntryPoint::class.java,
    )

    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO

    // ------------------------------------------------------------------ roots

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(
            projection ?: ROOT_PROJECTION,
        )
        cursor.newRow().apply {
            add(DocumentsContract.Root.COLUMN_ROOT_ID, ROOT_ID)
            add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, DOC_ROOT)
            add(DocumentsContract.Root.COLUMN_TITLE, ctx().getString(R.string.provider_root_name))
            add(DocumentsContract.Root.COLUMN_SUMMARY, ctx().getString(R.string.provider_root_summary))
            add(
                DocumentsContract.Root.COLUMN_FLAGS,
                DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD or
                    DocumentsContract.Root.FLAG_SUPPORTS_SEARCH,
            )
            add(DocumentsContract.Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, Long.MAX_VALUE)
            add(DocumentsContract.Root.COLUMN_CAPACITY_BYTES, Long.MAX_VALUE)
        }
        return cursor
    }

    // -------------------------------------------------------------- documents

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DOCUMENT_PROJECTION)
        includeDocument(cursor, documentId) ?: throw FileNotFoundException("Unknown document: $documentId")
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(projection ?: DOCUMENT_PROJECTION)
        runBlocking(ioDispatcher) {
            when (parentDocumentId) {
                DOC_ROOT -> {
                    repository.observeFolders().first().forEach { folder ->
                        includeFolder(cursor, folder)
                    }
                }
                else -> {
                    val folderId = parseFolderId(parentDocumentId)
                    repository.observeFiles(folderId).first().forEach { entry ->
                        includeFile(cursor, entry)
                    }
                }
            }
        }
        return cursor
    }

    private fun includeDocument(cursor: MatrixCursor, documentId: String): Boolean {
        var found = false
        runBlocking(ioDispatcher) {
            when {
                documentId == DOC_ROOT -> {
                    includeFolderRow(cursor, documentId, ctx().getString(R.string.provider_root_document))
                    found = true
                }
                documentId.startsWith(FOLDER_PREFIX) -> {
                    val folder = repositoryFolder(parseFolderId(documentId))
                    if (folder != null) {
                        includeFolder(cursor, folder)
                        found = true
                    }
                }
                documentId.startsWith(FILE_PREFIX) -> {
                    val entry = repositoryFile(parseFileId(documentId))
                    if (entry != null) {
                        includeFile(cursor, entry)
                        found = true
                    }
                }
            }
        }
        return found
    }

    private fun includeFolder(cursor: MatrixCursor, folder: VirtualFolderEntity) {
        includeFolderRow(cursor, folderDocId(folder.id), folder.name)
    }

    private fun includeFolderRow(cursor: MatrixCursor, documentId: String, displayName: String) {
        cursor.newRow().apply {
            add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, documentId)
            add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, displayName)
            add(DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.MIME_TYPE_DIR)
            add(DocumentsContract.Document.COLUMN_FLAGS, FOLDER_FLAGS)
            add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, 0L)
            add(DocumentsContract.Document.COLUMN_SIZE, 0L)
        }
    }

    private fun includeFile(cursor: MatrixCursor, entry: FileEntryEntity) {
        val isPending = entry.state == FileState.PENDING_UPLOAD
        val flags = if (isPending) {
            DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                DocumentsContract.Document.FLAG_SUPPORTS_DELETE
        } else {
            DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        }
        val size = if (isPending && entry.cachedPath != null) {
            File(entry.cachedPath!!).length()
        } else {
            entry.sizeBytes
        }
        cursor.newRow().apply {
            add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, fileDocId(entry.id))
            add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, entry.displayName)
            add(DocumentsContract.Document.COLUMN_MIME_TYPE, entry.mimeType)
            add(DocumentsContract.Document.COLUMN_FLAGS, flags)
            add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, entry.lastTouchedAt)
            add(DocumentsContract.Document.COLUMN_SIZE, size)
            if (isPending) {
                add(DocumentsContract.Document.COLUMN_SUMMARY, ctx().getString(R.string.provider_pending_upload))
            }
        }
    }

    // ------------------------------------------------------------------ open

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        signal?.throwIfCanceled()
        return when (documentId) {
            DOC_ROOT -> throw FileNotFoundException("The drive root is not a readable file")
            else -> {
                val entryId = parseFileIdOrNull(documentId)
                    ?: throw FileNotFoundException("Unknown document: $documentId")
                val wantsWrite = mode.contains('w') || mode.contains('t')
                if (wantsWrite) {
                    openForWrite(entryId)
                } else {
                    openForRead(entryId, signal)
                }
            }
        }
    }

    private fun openForRead(entryId: Long, signal: CancellationSignal?): ParcelFileDescriptor {
        val localFile = runBlocking(ioDispatcher) {
            val entry = repositoryFile(entryId) ?: throw FileNotFoundException("File gone: $entryId")
            if (entry.state == FileState.PENDING_UPLOAD) {
                entry.cachedPath?.let(::File) ?: throw FileNotFoundException("Pending upload has no local file")
            } else {
                engine.downloadToCache(entryId)
            }
        }
        return ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun openForWrite(entryId: Long): ParcelFileDescriptor {
        val localFile = runBlocking(ioDispatcher) {
            val entry = repositoryFile(entryId) ?: throw FileNotFoundException("File gone: $entryId")
            if (entry.state != FileState.PENDING_UPLOAD) {
                throw UnsupportedOperationException("Overwriting uploaded files is not supported; create a new document")
            }
            entry.cachedPath?.let(::File) ?: throw FileNotFoundException("Pending upload has no local file")
        }
        val writeMode = ParcelFileDescriptor.MODE_READ_WRITE or
            ParcelFileDescriptor.MODE_CREATE or
            ParcelFileDescriptor.MODE_TRUNCATE
        return ParcelFileDescriptor.open(localFile, writeMode)
    }

    // ---------------------------------------------------------------- create

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String =
        runBlocking(ioDispatcher) {
            when (parentDocumentId) {
                DOC_ROOT -> createUnder(null, mimeType, displayName)
                else -> {
                    val folderId = parseFolderIdOrNull(parentDocumentId)
                        ?: throw FileNotFoundException("Unknown parent: $parentDocumentId")
                    createUnder(folderId, mimeType, displayName)
                }
            }
        }

    private suspend fun createUnder(folderId: Long?, mimeType: String, displayName: String): String {
        val targetFolderId = folderId ?: repository.observeFolders().first().firstOrNull { it.isRoot }?.id
            ?: throw FileNotFoundException("Drive is not initialized yet")
        return if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            folderDocId(repository.createFolder(displayName).id)
        } else {
            val entry = repository.uploadFromUri(
                folderId = targetFolderId,
                uri = stageFromNothing(displayName, mimeType),
                displayName = displayName,
            )
            fileDocId(entry.id)
        }
    }

    /** Empty staging source for provider-created (write-later) documents. */
    private suspend fun stageFromNothing(displayName: String, mimeType: String): android.net.Uri {
        val uploadsDir = java.io.File(ctx().filesDir, "uploads").apply { mkdirs() }
        val placeholder = java.io.File(uploadsDir, "saf_${java.util.UUID.randomUUID()}_$displayName")
        placeholder.createNewFile()
        return android.net.Uri.fromFile(placeholder)
    }

    // ----------------------------------------------------------- delete/rename

    override fun deleteDocument(documentId: String) {
        runBlocking(ioDispatcher) {
            when (documentId) {
                DOC_ROOT -> throw UnsupportedOperationException("The TeleDisco drive root cannot be deleted")
                else -> {
                    parseFileIdOrNull(documentId)?.let { repository.deleteFile(it) }
                        ?: repository.deleteFolder(parseFolderId(documentId))
                }
            }
        }
    }

    override fun renameDocument(documentId: String, displayName: String): String = runBlocking(ioDispatcher) {
        val newId = when {
            documentId == DOC_ROOT -> documentId
            documentId.startsWith(FOLDER_PREFIX) -> {
                val folderId = parseFolderId(documentId)
                repository.renameFolder(folderId, displayName)
                documentId
            }
            documentId.startsWith(FILE_PREFIX) -> {
                val entryId = parseFileId(documentId)
                repository.renameFile(entryId, displayName)
                documentId
            }
            else -> throw FileNotFoundException("Unknown document: $documentId")
        }
        newId
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = runBlocking(ioDispatcher) {
        when {
            parentDocumentId == DOC_ROOT -> {
                documentId.startsWith(FOLDER_PREFIX) &&
                    repositoryFolder(parseFolderId(documentId)) != null
            }
            parentDocumentId.startsWith(FOLDER_PREFIX) -> {
                val parentFolderId = parseFolderId(parentDocumentId)
                val entry = parseFileIdOrNull(documentId)?.let { repositoryFile(it) }
                entry != null && entry.folderId == parentFolderId
            }
            else -> false
        }
    }

    // ----------------------------------------------------------------- helpers

    private fun repositoryFolder(folderId: Long): VirtualFolderEntity? = runBlocking(ioDispatcher) {
        entryPoint().repository().observeFolders().first().firstOrNull { it.id == folderId }
    }

    private fun repositoryFile(fileEntryId: Long): FileEntryEntity? = runBlocking(ioDispatcher) {
        entryPoint().repository().observeAllFiles().first().firstOrNull { it.id == fileEntryId }
    }

    private fun parseFolderId(documentId: String): Long =
        parseFolderIdOrNull(documentId) ?: throw FileNotFoundException("Unknown folder: $documentId")

    private fun parseFolderIdOrNull(documentId: String): Long? =
        documentId.removePrefix(FOLDER_PREFIX).toLongOrNull()
            ?.takeIf { documentId.startsWith(FOLDER_PREFIX) }

    private fun parseFileId(documentId: String): Long =
        parseFileIdOrNull(documentId) ?: throw FileNotFoundException("Unknown document: $documentId")

    private fun parseFileIdOrNull(documentId: String): Long? =
        documentId.removePrefix(FILE_PREFIX).toLongOrNull()
            ?.takeIf { documentId.startsWith(FILE_PREFIX) }

    companion object {
        const val AUTHORITY = "tech.xerife.teledisco.documents"
        private const val ROOT_ID = "teledisco_root"
        private const val DOC_ROOT = "root"
        private const val FOLDER_PREFIX = "f:"
        private const val FILE_PREFIX = "d:"

        private val FOLDER_FLAGS =
            DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE or
                DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_RENAME

        private val ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_ICON,
        )

        private val DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_SUMMARY,
        )

        private fun folderDocId(folderId: Long) = "$FOLDER_PREFIX$folderId"
        private fun fileDocId(fileEntryId: Long) = "$FILE_PREFIX$fileEntryId"
    }
}
