package tech.xerife.teledisco.tdlib

import org.drinkless.tdlib.TdApi

/** Error thrown for every TDLib error response, with FLOOD_WAIT parsing built in. */
class TdException(val code: Int, message: String) : Exception(message) {

    /** Seconds the server asked us to wait, when this is a 429 FLOOD_WAIT_X error. */
    val floodWaitSeconds: Int = FLOOD_WAIT_REGEX.find(message)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    val isFloodWait: Boolean get() = floodWaitSeconds > 0

    companion object {
        private val FLOOD_WAIT_REGEX = Regex("FLOOD_WAIT_(\\d+)")
        const val RATE_LIMIT_CODE = 429
    }
}

/** Minimal reference to a remote TDLib file. */
data class TelegramFileRef(
    val fileId: Int,
    val sizeBytes: Long,
    val localPath: String?,
)

/** Kind of an indexed Telegram message. */
enum class MessageKind { DOCUMENT, PHOTO, VIDEO, AUDIO, MANIFEST, OTHER }

/**
 * A Telegram message parsed into the flat shape the TeleDisco index needs.
 * Built by [parseMessage] from raw TDLib [TdApi.Message] objects.
 */
data class ParsedMessage(
    val messageId: Long,
    val chatId: Long,
    val kind: MessageKind,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val fileRef: TelegramFileRef?,
    val thumbnailFileId: Int,
    val captionText: String,
)

fun TdApi.File.asRef(): TelegramFileRef = TelegramFileRef(
    fileId = id,
    sizeBytes = if (expectedSize > 0) expectedSize else size,
    localPath = local.path.takeIf { it.isNotBlank() },
)

/** Flattens a TDLib message into a [ParsedMessage]; kind OTHER for unsupported content. */
fun parseMessage(message: TdApi.Message): ParsedMessage {
    val caption = captionText(message)
    return when (val content = message.content) {
        is TdApi.MessageDocument -> {
            val document = content.document
            val name = document.fileName.takeIf { it.isNotBlank() } ?: caption ?: "ملف_$message.id"
            val isManifest = name == MANIFEST_FILE_NAME
            ParsedMessage(
                messageId = message.id,
                chatId = message.chatId,
                kind = if (isManifest) MessageKind.MANIFEST else MessageKind.DOCUMENT,
                displayName = name,
                mimeType = document.mimeType.ifBlank { "application/octet-stream" },
                sizeBytes = document.document.asRef().sizeBytes,
                fileRef = document.document.asRef(),
                thumbnailFileId = document.thumbnail?.photo?.id ?: 0,
                captionText = caption ?: "",
            )
        }
        is TdApi.MessagePhoto -> {
            val biggest = content.photo.sizes.maxByOrNull { it.width * it.height }
            val file = biggest?.photo
            ParsedMessage(
                messageId = message.id,
                chatId = message.chatId,
                kind = MessageKind.PHOTO,
                displayName = caption ?: "صورة_$message.id.jpg",
                mimeType = "image/jpeg",
                sizeBytes = file?.asRef()?.sizeBytes ?: 0L,
                fileRef = file?.asRef(),
                thumbnailFileId = file?.id ?: 0,
                captionText = caption ?: "",
            )
        }
        is TdApi.MessageVideo -> {
            val video = content.video
            val name = video.fileName.takeIf { it.isNotBlank() } ?: caption ?: "فيديو_$message.id.mp4"
            ParsedMessage(
                messageId = message.id,
                chatId = message.chatId,
                kind = MessageKind.VIDEO,
                displayName = name,
                mimeType = video.mimeType.ifBlank { "video/mp4" },
                sizeBytes = video.video.asRef().sizeBytes,
                fileRef = video.video.asRef(),
                thumbnailFileId = video.thumbnail?.photo?.id ?: 0,
                captionText = caption ?: "",
            )
        }
        is TdApi.MessageAudio -> {
            val audio = content.audio
            val name = audio.fileName.takeIf { it.isNotBlank() }
                ?: listOfNotNull(audio.title, audio.performer).joinToString(" - ").takeIf { it.isNotBlank() }
                ?: "صوت_$message.id.mp3"
            ParsedMessage(
                messageId = message.id,
                chatId = message.chatId,
                kind = MessageKind.AUDIO,
                displayName = name,
                mimeType = audio.mimeType.ifBlank { "audio/mpeg" },
                sizeBytes = audio.audio.asRef().sizeBytes,
                fileRef = audio.audio.asRef(),
                thumbnailFileId = audio.albumCoverThumbnail?.photo?.id ?: 0,
                captionText = caption ?: "",
            )
        }
        else -> ParsedMessage(
            messageId = message.id,
            chatId = message.chatId,
            kind = MessageKind.OTHER,
            displayName = "",
            mimeType = "",
            sizeBytes = 0L,
            fileRef = null,
            thumbnailFileId = 0,
            captionText = caption ?: "",
        )
    }
}

/** The TeleDisco manifest is always uploaded with this exact file name. */
const val MANIFEST_FILE_NAME = "manifest.json"

private fun captionText(message: TdApi.Message): String? {
    val formatted = when (val content = message.content) {
        is TdApi.MessageDocument -> content.caption
        is TdApi.MessagePhoto -> content.caption
        is TdApi.MessageVideo -> content.caption
        is TdApi.MessageAudio -> content.caption
        else -> null
    } ?: return null
    return formatted.text.takeIf { it.isNotBlank() }
}
