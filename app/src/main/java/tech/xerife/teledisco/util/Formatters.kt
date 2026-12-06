package tech.xerife.teledisco.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor

/** Human-readable formatting shared by the UI and the DocumentsProvider. */
object Formatters {

    /** Arabic-unit byte formatter: 0 B … 1.42 ك.ب … 3.51 ج.ب. */
    fun bytes(value: Long): String {
        if (value <= 0L) return "0"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val tb = gb * 1024.0
        return when {
            value < kb -> "$value"
            value < mb -> formatOne(value / kb) + " ك.ب"
            value < gb -> formatOne(value / mb) + " م.ب"
            value < tb -> formatOne(value / gb) + " ج.ب"
            else -> formatOne(value / tb) + " ت.ب"
        }
    }

    /** Speed suffix formatting: value is bytes/second. */
    fun speed(bytesPerSecond: Long): String = bytes(bytesPerSecond)

    private fun formatOne(value: Double): String {
        val rounded = floor(value * 10.0 + 0.5) / 10.0
        return if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    /** Remaining-time formatter for transfers. */
    fun eta(seconds: Long): String {
        if (seconds <= 0L) return "0 ث"
        val s = seconds % 60
        val m = (seconds / 60) % 60
        val h = seconds / 3600
        return when {
            h > 0 -> "${h}س ${m}د"
            m > 0 -> "${m}د ${s}ث"
            else -> "${s}ث"
        }
    }

    /** Countdown for the OTP resend timer, e.g. 01:24. */
    fun countdown(seconds: Long): String {
        val m = seconds / 60
        val s = seconds % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    /** Date-time for "last sync" rows. */
    fun dateTime(millis: Long): String {
        if (millis <= 0L) return "—"
        val format = SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.getDefault())
        return format.format(Date(millis))
    }

    /** Safe file-name for Telegram captions and manifests. */
    fun sanitizeFileName(name: String): String =
        name.replace('/', '_').replace('\\', '_').take(200)
}
