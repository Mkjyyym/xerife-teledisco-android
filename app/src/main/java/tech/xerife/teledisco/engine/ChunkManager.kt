package tech.xerife.teledisco.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tech.xerife.teledisco.util.Formatters
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Automatic chunking and reassembly engine.
 *
 * Files larger than [CHUNK_THRESHOLD_BYTES] are split into sequential chunks of
 * [CHUNK_SIZE_BYTES] (each safely below Telegram's 2 GB per-file limit). Every
 * chunk and the whole file get a SHA-256 checksum; a structured JSON manifest
 * message travels alongside the chunks inside the private channel, so the file
 * can be reassembled and verified transparently on download or streaming.
 */
object ChunkManager {

    /** Files above this size are chunked (~1.9 GB). */
    const val CHUNK_THRESHOLD_BYTES: Long = 1_900_000_000L

    /** Chunk size; also below Telegram's 2 GB upload cap. */
    const val CHUNK_SIZE_BYTES: Long = 1_900_000_000L

    const val MANIFEST_MAGIC = "XerifeTeleDisco-Manifest-v1"

    val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** One planned part of the source file. */
    data class ChunkPlan(val index: Int, val offsetInFile: Long, val sizeBytes: Long)

    @Serializable
    data class ChunkSpec(
        val index: Int,
        val sizeBytes: Long,
        val sha256: String,
        val messageId: Long,
    )

    @Serializable
    data class ChunkManifest(
        val magic: String,
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val sha256: String,
        val chunkSize: Long,
        val chunks: List<ChunkSpec>,
    )

    fun shouldChunk(sizeBytes: Long): Boolean = sizeBytes > CHUNK_THRESHOLD_BYTES

    fun planChunks(totalSizeBytes: Long): List<ChunkPlan> {
        val plans = mutableListOf<ChunkPlan>()
        var offset = 0L
        var index = 0
        while (offset < totalSizeBytes) {
            val size = minOf(CHUNK_SIZE_BYTES, totalSizeBytes - offset)
            plans += ChunkPlan(index = index, offsetInFile = offset, sizeBytes = size)
            offset += size
            index += 1
        }
        return plans
    }

    /** Streaming SHA-256 of a file (constant memory regardless of file size). */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Copies [plan] bytes of [source] starting at [plan.offsetInFile] into
     * [destination], returning the chunk's SHA-256 checksum.
     */
    fun writeChunkFile(source: File, plan: ChunkPlan, destination: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(source).use { input ->
            var skipped = 0L
            while (skipped < plan.offsetInFile) {
                val toSkip = minOf(1L shl 20, plan.offsetInFile - skipped)
                val skippedNow = input.skip(toSkip)
                if (skippedNow <= 0) break
                skipped += skippedNow
            }
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(1 shl 20)
                var remaining = plan.sizeBytes
                while (remaining > 0) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    remaining -= read
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Serializes the manifest to the JSON document uploaded next to the chunks. */
    fun serializeManifest(manifest: ChunkManifest): String =
        json.encodeToString(ChunkManifest.serializer(), manifest)

    fun deserializeManifest(payload: String): ChunkManifest =
        json.decodeFromString(ChunkManifest.serializer(), payload)

    fun isManifestDocument(fileName: String, payloadPreview: String): Boolean =
        fileName == "manifest.json" || payloadPreview.trimStart().startsWith("{\"magic\":\"$MANIFEST_MAGIC")

    /**
     * Appends every chunk file (ordered by index) into [destination] and verifies
     * the combined SHA-256 against [expectedSha256] when it is known.
     */
    fun reassemble(chunkFiles: List<Pair<Int, File>>, destination: File, expectedSha256: String?): String {
        require(chunkFiles.isNotEmpty()) { "No chunk files to reassemble" }
        FileOutputStream(destination).use { output ->
            chunkFiles.sortedBy { it.first }.forEach { (_, chunkFile) ->
                FileInputStream(chunkFile).use { input ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
        return if (expectedSha256.isNullOrBlank()) {
            sha256(destination)
        } else {
            val actual = sha256(destination)
            check(actual.equals(expectedSha256, ignoreCase = true)) {
                "Checksum mismatch after reassembly: expected $expectedSha256, got $actual"
            }
            actual
        }
    }

    /** Human-readable caption placed on each chunk message inside the channel. */
    fun chunkCaption(index: Int, total: Int): String =
        "TeleDisco chunk ${index + 1}/$total • ${Formatters.bytes(CHUNK_SIZE_BYTES)}"
}
