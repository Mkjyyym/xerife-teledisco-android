package tech.xerife.teledisco.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records uncaught exceptions before the process dies, so a crash on a real phone
 * leaves evidence instead of the app simply vanishing.
 *
 * The report is written to `files/crashes/last-crash.txt` and mirrored to the app's
 * external files directory when that is available, and a notification with the first
 * lines of the stack trace is posted when the app is allowed to notify. The previous
 * default handler still runs, so normal crash reporting is unchanged.
 */
object CrashLogger {

    private const val TAG = "CrashLogger"
    private const val CHANNEL_ID = "xerife_crashes"
    private const val NOTIFICATION_ID = 4711
    const val REPORT_FILE_NAME = "last-crash.txt"

    /** Installs the handler. Safe to call once per process, from Application.onCreate. */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(appContext, thread, error) }
                .onFailure { Log.w(TAG, "Could not write the crash report", it) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun record(context: Context, thread: Thread, error: Throwable) {
        val report = buildReport(thread, error)
        Log.e(TAG, report)
        runCatching {
            val dir = File(context.filesDir, "crashes").apply { mkdirs() }
            File(dir, REPORT_FILE_NAME).writeText(report)
        }
        runCatching {
            val external = context.getExternalFilesDir(null) ?: return@runCatching
            File(external, REPORT_FILE_NAME).writeText(report)
        }
        runCatching { notify(context, error) }
    }

    private fun buildReport(thread: Thread, error: Throwable): String = buildString {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        appendLine("Xerife TeleDisco crash report")
        appendLine("time: $stamp")
        appendLine("thread: ${thread.name}")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("android: ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT})")
        appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine()
        appendLine(Log.getStackTraceString(error))
    }

    private fun notify(context: Context, error: Throwable) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(tech.xerife.teledisco.R.string.app_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }
        val headline = error.stackTraceToString().lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?: error.toString()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Xerife TeleDisco stopped")
            .setContentText(headline.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(headline.take(600)))
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
