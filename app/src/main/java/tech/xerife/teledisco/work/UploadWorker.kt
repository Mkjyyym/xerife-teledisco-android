package tech.xerife.teledisco.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import tech.xerife.teledisco.data.db.FileEntryDao
import tech.xerife.teledisco.data.db.FileState
import tech.xerife.teledisco.engine.TransferEngine
import tech.xerife.teledisco.tdlib.TdException
import java.io.File

/**
 * Uploads a file that was created through the system DocumentsProvider (or the
 * in-app picker). Waits for the local staging file to stop growing, then hands
 * the actual transfer to [TransferEngine]. Retries on Telegram rate limits.
 */
@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val engine: TransferEngine,
    private val fileEntryDao: FileEntryDao,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getLong(KEY_FILE_ENTRY_ID, -1L)
        if (entryId <= 0L) return Result.failure()

        val entry = fileEntryDao.getById(entryId) ?: return Result.failure()
        if (entry.state == FileState.INDEXED) return Result.success()
        val source = entry.cachedPath?.let(::File) ?: return Result.failure()
        if (!source.exists()) return Result.failure()

        if (!waitForStableSize(source)) {
            return Result.retry() // file is still being written by the provider client
        }
        fileEntryDao.update(entry.copy(sizeBytes = source.length()))

        return try {
            engine.uploadFileEntry(entryId)
            Result.success()
        } catch (flood: TdException) {
            if (flood.isFloodWait || runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } catch (canceled: tech.xerife.teledisco.engine.TransferCanceledException) {
            Result.success() // user canceled: nothing more to do
        } catch (error: Exception) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    /** Samples the file size 3 times; true when it is stable and non-empty. */
    private fun waitForStableSize(file: File): Boolean {
        var lastSize = -1L
        var samples = 0
        while (samples < STABLE_SAMPLES) {
            val size = file.length()
            if (size > 0L && size == lastSize) return true
            lastSize = size
            samples += 1
            Thread.sleep(SAMPLE_DELAY_MS)
        }
        return file.length() == lastSize && file.length() > 0L
    }

    companion object {
        const val KEY_FILE_ENTRY_ID = "file_entry_id"
        const val TAG = "xerife_upload"
        private const val STABLE_SAMPLES = 3
        private const val SAMPLE_DELAY_MS = 1500L
        private const val MAX_ATTEMPTS = 5
    }
}
