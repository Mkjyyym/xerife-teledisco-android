package tech.xerife.teledisco

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.di.ApplicationScope
import javax.inject.Inject

/**
 * Application entry: Hilt container + WorkManager factory wiring + notification
 * channels for transfers and background sync.
 */
@HiltAndroidApp
class XerifeApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var repository: TeleDiscoRepository

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        // Boot the TDLib client as early as possible: with saved encrypted
        // credentials this resumes the session automatically.
        applicationScope.launch {
            repository.initialize()
            repository.startLiveMessageIndexing()
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val transfersChannel = NotificationChannel(
            CHANNEL_TRANSFERS,
            getString(R.string.transfers_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.transfers_notification_channel_desc)
        }
        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            getString(R.string.notification_channel_sync),
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = getString(R.string.notification_channel_sync_desc)
        }
        manager.createNotificationChannel(transfersChannel)
        manager.createNotificationChannel(syncChannel)
    }

    companion object {
        const val CHANNEL_TRANSFERS = "xerife_transfers"
        const val CHANNEL_SYNC = "xerife_sync"
    }
}
