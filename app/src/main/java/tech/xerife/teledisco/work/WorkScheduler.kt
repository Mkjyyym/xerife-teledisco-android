package tech.xerife.teledisco.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import tech.xerife.teledisco.data.prefs.SyncInterval
import java.util.concurrent.TimeUnit

/** Central WorkManager scheduling for sync and upload jobs. */
object WorkScheduler {

    private const val UNIQUE_PERIODIC_SYNC = "xerife_periodic_sync"
    private const val UNIQUE_SYNC_NOW = "xerife_sync_now"

    /** Enqueues a one-shot upload for a pending DocumentsProvider-created file. */
    fun enqueueUpload(context: Context, fileEntryId: Long) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(androidx.work.workDataOf(UploadWorker.KEY_FILE_ENTRY_ID to fileEntryId))
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(UploadWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "xerife_upload_$fileEntryId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Runs an immediate manual sync. */
    fun enqueueSyncNow(context: Context, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraints(wifiOnly))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(SyncWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SYNC_NOW,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Creates or updates the periodic background sync job. */
    fun schedulePeriodicSync(context: Context, interval: SyncInterval, wifiOnly: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (interval.minutes == null) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC_SYNC)
            return
        }
        val request = PeriodicWorkRequestBuilder<SyncWorker>(interval.minutes!!.toLong(), TimeUnit.MINUTES)
            .setConstraints(networkConstraints(wifiOnly))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(SyncWorker.TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_SYNC,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_SYNC)
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelAllWork()
    }

    private fun networkConstraints(wifiOnly: Boolean): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
}
