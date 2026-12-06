package tech.xerife.teledisco.engine

import tech.xerife.teledisco.tdlib.TdException
import tech.xerife.teledisco.tdlib.TdLibClientManager
import kotlin.math.min

/**
 * Seekable read handle over a single logical TeleDisco file (single or chunked).
 *
 * Reads are served from an in-memory 256 KiB block cache that is always aligned
 * to TDLib's 1 KiB `readFilePart` boundaries; for chunked files the virtual
 * offset is mapped onto (chunk, offset-inside-chunk) and blocks never cross a
 * chunk boundary, so each underlying read stays a valid server request.
 */
class StreamHandle internal constructor(
    private val engine: TransferEngine,
    val sizeBytes: Long,
    private val chunkStarts: List<Long>,
    private val chunkSizes: List<Long>,
    private val fileIds: List<Int>,
) {
    private val lock = Any()
    private var blockFileId: Int = 0
    private var blockStart: Long = -1L
    private var blockData: ByteArray? = null

    /**
     * Copies at most [length] bytes starting at [offset] into [buffer] at
     * [bufferOffset]. Returns the number of bytes copied, or -1 at EOF.
     */
    suspend fun readAt(offset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int {
        if (offset >= sizeBytes) return -1
        synchronized(lock) {
            val requestedEnd = min(offset + length, sizeBytes)
            var copied = 0
            while (offset + copied < requestedEnd) {
                val virtualPosition = offset + copied
                val chunkIndex = locateChunk(virtualPosition)
                val chunkStart = chunkStarts[chunkIndex]
                val chunkSize = chunkSizes[chunkIndex]
                val inChunkOffset = virtualPosition - chunkStart
                val alignedOffset = inChunkOffset - (inChunkOffset % TdLibClientManager.READ_ALIGNMENT)
                val data = ensureBlock(fileIds[chunkIndex], alignedOffset, chunkSize)
                val blockRelative = (inChunkOffset - alignedOffset).toInt()
                val available = data.size - blockRelative
                if (available <= 0) throw TdException(0, "نطاق قراءة غير صالح داخل الملف")
                val take = minOf(
                    available.toLong(),
                    requestedEnd - virtualPosition,
                ).toInt()
                System.arraycopy(data, blockRelative, buffer, bufferOffset + copied, take)
                copied += take
            }
            return copied
        }
    }

    fun close() {
        synchronized(lock) {
            blockData = null
            blockStart = -1L
            blockFileId = 0
        }
    }

    private fun locateChunk(virtualOffset: Long): Int {
        for (index in chunkStarts.indices) {
            if (virtualOffset < chunkStarts[index] + chunkSizes[index]) return index
        }
        return chunkStarts.indices.last
    }

    private suspend fun ensureBlock(fileId: Int, alignedStart: Long, chunkSize: Long): ByteArray {
        if (blockFileId == fileId && blockStart == alignedStart) {
            blockData?.let { return it }
        }
        var count = min(BLOCK_BYTES.toLong(), chunkSize - alignedStart)
        val isFinalPart = alignedStart + count >= chunkSize
        if (!isFinalPart) {
            count = minOf(count, TdLibClientManager.MAX_READ_PART_BYTES)
        }
        if (count <= 0) {
            count = minOf(TdLibClientManager.READ_ALIGNMENT, chunkSize - alignedStart)
        }
        val data = engine.readRemoteBlock(fileId, alignedStart, count)
        blockFileId = fileId
        blockStart = alignedStart
        blockData = data
        return data
    }

    companion object {
        private const val BLOCK_BYTES = 262_144L // 256 KiB
    }
}
