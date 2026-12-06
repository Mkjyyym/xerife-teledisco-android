package tech.xerife.teledisco.util

import android.webkit.MimeTypeMap

/** High-level file categories used for badges in the Explorer and Dashboard. */
enum class FileType {
    VIDEO,
    IMAGE,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    PROGRAM,
    OTHER,
    ;

    companion object {
        private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cab", "iso")
        private val programExtensions = setOf("apk", "exe", "msi", "dmg", "deb", "rpm", "appimage", "jar")
        private val documentExtensions = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "rtf", "odt", "csv", "epub",
        )

        /** Detects the badge category from the file name and MIME type. */
        fun detect(fileName: String, mimeType: String): FileType {
            val extension = fileName.substringAfterLast('.', "").lowercase()
            val mime = mimeType.lowercase()
            return when {
                mime.startsWith("video/") -> VIDEO
                mime.startsWith("image/") -> IMAGE
                mime.startsWith("audio/") -> AUDIO
                extension in archiveExtensions || mime == "application/zip" ||
                    mime == "application/x-rar-compressed" || mime == "application/x-7z-compressed" ||
                    mime == "application/gzip" || mime == "application/x-tar" -> ARCHIVE
                extension in programExtensions || mime == "application/vnd.android.package-archive" ||
                    mime == "application/x-msdownload" -> PROGRAM
                extension in documentExtensions || mime == "application/pdf" ||
                    mime.startsWith("text/") -> DOCUMENT
                else -> OTHER
            }
        }
    }
}

/** MIME-type helpers for uploads through SAF / picker flows. */
object MimeTypes {
    private const val FALLBACK = "application/octet-stream"

    /** Guesses a MIME type from the file name extension. */
    fun fromFileName(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension.isBlank()) return FALLBACK
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: FALLBACK
    }

    /** Ensures a non-blank, generic-safe MIME type. */
    fun normalize(mimeType: String, fileName: String): String =
        mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: fromFileName(fileName)
}
