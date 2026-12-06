package tech.xerife.teledisco.work

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import tech.xerife.teledisco.MainActivity
import tech.xerife.teledisco.R
import tech.xerife.teledisco.XerifeApp
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.tdlib.TdException

/**
 * Periodic / manual background sync. Runs as a dataSync foreground service with
 * an Arabic progress notification, retries with exponential backoff on TDLib
 * `FLOOD_WAIT_X` rate-limit errors, and respects the Wi-Fi-only setting.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: TeleDiscoRepository,
    private val settingsRepository: SettingsRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.settings.first()
        if (settings.wifiOnly && !isOnWifi()) {
            return Result.success() // skipped: constraints also enforce Wi-Fi-only
        }
        return try {
            setForeground(foregroundInfo())
            repository.syncFromTelegram()
            settingsRepository.markSynced()
            Result.success()
        } catch (flood: TdException) {
            if (flood.isFloodWait || runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } catch (error: Exception) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    private fun foregroundInfo(): ForegroundInfo {
        val notification = buildNotification(
            applicationContext.getString(R.string.sync_notification_title),
            applicationContext.getString(R.string.sync_notification_text),
        )
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val launchIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(applicationContext, XerifeApp.CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent)
            .build()
    }

    private fun isOnWifi(): Boolean {
        val manager = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    companion object {
        const val TAG = "xerife_sync"
        private const val NOTIFICATION_ID = 1002
        private const val MAX_ATTEMPTS = 5
    }
}
