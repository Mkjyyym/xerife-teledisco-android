package tech.xerife.teledisco.work

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tech.xerife.teledisco.MainActivity
import tech.xerife.teledisco.R
import tech.xerife.teledisco.XerifeApp
import tech.xerife.teledisco.engine.TransferBus
import tech.xerife.teledisco.util.Formatters
import javax.inject.Inject
import dagger.hilt.android.AndroidEntryPoint

/**
 * Foreground service (type `dataSync`) that mirrors live transfer progress into
 * an Arabic ongoing notification with pause / resume / cancel actions.
 */
@AndroidEntryPoint
class TransferForegroundService : Service() {

    @Inject
    lateinit var transferBus: TransferBus

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        startInForeground(initialNotification())
        serviceScope.launch {
            transferBus.transfers.collect { transfers ->
                val active = transfers.filter { it.state in TransferBus.ACTIVE_STATES }
                if (active.isEmpty()) {
                    NotificationManagerCompat.from(this@TransferForegroundService).cancel(NOTIFICATION_ID)
                    stopSelf()
                } else {
                    updateNotification(active)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> intent.getStringExtra(EXTRA_TRANSFER_ID)?.let { transferBus.pause(it) }
            ACTION_RESUME -> intent.getStringExtra(EXTRA_TRANSFER_ID)?.let { transferBus.resume(it) }
            ACTION_CANCEL -> intent.getStringExtra(EXTRA_TRANSFER_ID)?.let { transferBus.cancel(it) }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun initialNotification(): Notification = buildNotification(
        title = getString(R.string.transfers_foreground_title),
        text = getString(R.string.transfers_foreground_idle),
        progressTransfer = null,
    )

    private fun updateNotification(active: List<tech.xerife.teledisco.engine.TransferUiState>) {
        val primary = active.first()
        val totalSpeed = active.sumOf { it.speedBps }
        val text = getString(
            R.string.transfers_foreground_running,
            active.size,
            Formatters.speed(totalSpeed),
        )
        val notification = buildNotification(
            title = primary.displayName,
            text = text,
            progressTransfer = primary,
        )
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        title: String,
        text: String,
        progressTransfer: tech.xerife.teledisco.engine.TransferUiState?,
    ): Notification {
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, XerifeApp.CHANNEL_TRANSFERS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent)

        progressTransfer?.let { transfer ->
            if (transfer.totalBytes > 0) {
                builder.setProgress(100, (transfer.fraction * 100).toInt(), false)
            } else {
                builder.setProgress(0, 0, true)
            }
            val chunkText = if (transfer.chunkCount > 1) {
                getString(R.string.transfers_chunk_progress, transfer.chunkIndex, transfer.chunkCount)
            } else {
                null
            }
            if (chunkText != null) builder.setSubText(chunkText)

            when (transfer.state) {
                "PAUSED" -> builder.addAction(
                    0,
                    getString(R.string.transfers_resume),
                    controlPendingIntent(transfer.id, ACTION_RESUME, 1),
                )
                else -> builder.addAction(
                    0,
                    getString(R.string.transfers_pause),
                    controlPendingIntent(transfer.id, ACTION_PAUSE, 1),
                )
            }
            builder.addAction(
                0,
                getString(R.string.transfers_cancel),
                controlPendingIntent(transfer.id, ACTION_CANCEL, 2),
            )
        }
        return builder.build()
    }

    private fun controlPendingIntent(transferId: String, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            (transferId.hashCode() * 31 + requestCode),
            Intent(this, TransferForegroundService::class.java).setAction(action)
                .putExtra(EXTRA_TRANSFER_ID, transferId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 2001
        private const val EXTRA_TRANSFER_ID = "transfer_id"
        private const val ACTION_PAUSE = "tech.xerife.teledisco.action.PAUSE"
        private const val ACTION_RESUME = "tech.xerife.teledisco.action.RESUME"
        private const val ACTION_CANCEL = "tech.xerife.teledisco.action.CANCEL"

        /** Starts the service when a transfer begins (safe no-op if not allowed). */
        fun start(context: android.content.Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, TransferForegroundService::class.java))
            }
        }
    }
}
