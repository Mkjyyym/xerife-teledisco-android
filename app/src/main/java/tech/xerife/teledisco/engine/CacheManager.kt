package tech.xerife.teledisco.engine

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local LRU cache for downloaded media, thumbnails and staging files.
 *
 * - `td_cache/files/` and `td_cache/thumbs/` count towards the user-configured
 *   limit (1–10 GB) and are evicted least-recently-used first.
 * - `td_tmp/` holds in-flight staging data (chunk reassembly) and is never
 *   evicted while a transfer is running; it is wiped by [clearAll].
 */
@Singleton
class CacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cacheRoot: File get() = File(context.cacheDir, "td_cache").apply { mkdirs() }
    private val filesDir: File get() = File(cacheRoot, "files").apply { mkdirs() }
    private val thumbsDir: File get() = File(cacheRoot, "thumbs").apply { mkdirs() }
    private val tmpDir: File get() = File(context.cacheDir, "td_tmp").apply { mkdirs() }

    fun allocateCacheFile(name: String): File = File(filesDir, name)

    fun allocateThumbnailFile(name: String): File = File(thumbsDir, name)

    fun allocateStagingFile(name: String): File = File(tmpDir, name)

    /** Marks a cache file as most-recently-used. */
    fun touch(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    /** Total bytes occupied by the LRU-managed cache (files + thumbnails). */
    fun currentUsageBytes(): Long = directorySize(filesDir) + directorySize(thumbsDir)

    /**
     * Evicts least-recently-used files until usage is under [limitBytes].
     * Returns the number of files removed.
     */
    fun enforceLimit(limitBytes: Long): Int {
        var removed = 0
        var usage = currentUsageBytes()
        if (usage <= limitBytes) return removed
        val candidates = (filesDir.listFiles()?.toList() ?: emptyList()) +
            (thumbsDir.listFiles()?.toList() ?: emptyList())
        for (file in candidates.sortedBy { it.lastModified() }) {
            if (usage <= limitBytes) break
            val size = file.length()
            if (file.delete()) {
                usage -= size
                removed += 1
            }
        }
        return removed
    }

    /** Deletes everything in the LRU cache and the staging directory. */
    fun clearAll() {
        filesDir.listFiles()?.forEach { it.delete() }
        thumbsDir.listFiles()?.forEach { it.delete() }
        tmpDir.listFiles()?.forEach { it.delete() }
    }

    /** Wipes only the staging area (safe while keeping the main cache). */
    fun clearStaging() {
        tmpDir.listFiles()?.forEach { it.delete() }
    }

    private fun directorySize(directory: File): Long =
        directory.listFiles()?.sumOf { it.length() } ?: 0L
}
