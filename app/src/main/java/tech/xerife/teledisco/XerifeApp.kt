package tech.xerife.teledisco

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.di.ApplicationScope
import tech.xerife.teledisco.tdlib.AuthState
import tech.xerife.teledisco.tdlib.TdLibClientManager
import tech.xerife.teledisco.util.CrashLogger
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

    @Inject
    lateinit var tdManager: TdLibClientManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        createNotificationChannels()
        // Boot the TDLib client as early as possible: with saved encrypted
        // credentials this resumes the session automatically.
        runCatching { tdManager.ensureClientStarted() }
            .onFailure { Log.e(TAG, "TDLib client failed to start", it) }
        // Startup work is best effort. It must never take the process down with it, and
        // anything that needs the signed-in user is deferred until Telegram authorizes
        // the session (see the authState collector below).
        applicationScope.launch {
            runCatching { repository.initialize() }
                .onFailure { Log.e(TAG, "Startup initialization failed", it) }
            runCatching { repository.startLiveMessageIndexing() }
                .onFailure { Log.e(TAG, "Live indexing could not start", it) }
        }
        applicationScope.launch {
            tdManager.authState.collect { state ->
                if (state is AuthState.Ready) {
                    runCatching { repository.onAuthorized() }
                        .onFailure { Log.e(TAG, "Post-login setup failed", it) }
                }
            }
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
        private const val TAG = "XerifeApp"
        const val CHANNEL_TRANSFERS = "xerife_transfers"
        const val CHANNEL_SYNC = "xerife_sync"
    }
}
