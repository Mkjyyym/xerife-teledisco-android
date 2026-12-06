package tech.xerife.teledisco.media

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.runBlocking
import tech.xerife.teledisco.engine.StreamHandle
import tech.xerife.teledisco.engine.TransferEngine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Media3 `DataSource` that streams any TeleDisco file (single or chunked)
 * directly from Telegram through TDLib, with seekable random access.
 *
 * URI scheme: `teledisco://file/<fileEntryId>`.
 */
@Singleton
class TelegramMediaDataSource @Inject constructor(
    private val engine: TransferEngine,
) : BaseDataSource(true) {

    private var streamHandle: StreamHandle? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun getUri(): android.net.Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        val entryId = dataSpec.uri.lastPathSegment?.toLongOrNull()
            ?: throw java.io.IOException("Invalid TeleDisco media URI: ${dataSpec.uri}")
        val handle = runBlocking { engine.openStreamHandle(entryId) }
        streamHandle = handle
        readPosition = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            handle.sizeBytes - dataSpec.position
        }
        opened = true
        transferInitializing(dataSpec)
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val handle = streamHandle ?: throw java.io.IOException("DataSource is not open")
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = runBlocking {
            handle.readAt(readPosition, buffer, offset, toRead)
        }
        if (read <= 0) {
            bytesRemaining = 0L
            return C.RESULT_END_OF_INPUT
        }
        readPosition += read
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun close() {
        streamHandle?.close()
        streamHandle = null
        if (opened) {
            opened = false
            transferEnded()
        }
        readPosition = 0L
        bytesRemaining = 0L
    }

    /** Factory wired into ExoPlayer's DefaultDataSource chain. */
    class Factory @Inject constructor(
        private val engine: TransferEngine,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramMediaDataSource(engine)
    }
}
