package tech.xerife.teledisco.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.xerife.teledisco.data.db.FileEntryDao
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.engine.TransferEngine
import tech.xerife.teledisco.media.TelegramMediaDataSource
import tech.xerife.teledisco.util.FileType
import java.io.File
import javax.inject.Inject

/** Player screen state for one file entry. */
data class PlayerUiState(
    val entry: FileEntryEntity? = null,
    val fileType: FileType = FileType.OTHER,
    val isPlayableMedia: Boolean = false,
    val isImage: Boolean = false,
    val imageBitmap: Bitmap? = null,
    val isLoading: Boolean = true,
    val isError: Boolean = false,
)

/**
 * Owns the [ExoPlayer] wired to [TelegramMediaDataSource] so video/audio plays
 * straight from Telegram without a full download; images are decoded from the
 * LRU cache. The player is released in [onCleared].
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileEntryDao: FileEntryDao,
    private val engine: TransferEngine,
    private val dataSourceFactory: TelegramMediaDataSource.Factory,
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _isBuffering = MutableStateFlow(true)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    /** Created on the main thread once the entry is known to be audio/video. */
    var player: ExoPlayer? = null
        private set

    private var boundFileEntryId: Long = -1L

    /** Loads the entry and prepares the correct presentation path. */
    fun load(fileEntryId: Long) {
        if (boundFileEntryId == fileEntryId) return
        boundFileEntryId = fileEntryId
        viewModelScope.launch(Dispatchers.IO) {
            val entry = fileEntryDao.getById(fileEntryId)
            if (entry == null) {
                _state.value = PlayerUiState(isLoading = false, isError = true)
                return@launch
            }
            val fileType = FileType.detect(entry.displayName, entry.mimeType)
            val isImage = fileType == FileType.IMAGE
            val playable = fileType == FileType.VIDEO || fileType == FileType.AUDIO
            _state.value = PlayerUiState(
                entry = entry,
                fileType = fileType,
                isPlayableMedia = playable,
                isImage = isImage,
                isLoading = isImage,
            )
            when {
                playable -> withContext(Dispatchers.Main) { preparePlayer(fileEntryId) }
                isImage -> decodeImage(fileEntryId)
                else -> _state.value = _state.value.copy(isLoading = false, isError = true)
            }
        }
    }

    private suspend fun decodeImage(fileEntryId: Long) {
        runCatching {
            val file = engine.downloadToCache(fileEntryId)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.inSampleSize = calculateInSampleSize(options, MAX_IMAGE_DIMENSION)
            options.inJustDecodeBounds = false
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            _state.value = _state.value.copy(
                imageBitmap = bitmap,
                isLoading = false,
                isError = bitmap == null,
            )
        }.onFailure {
            _state.value = _state.value.copy(isLoading = false, isError = true)
        }
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, maxDimension: Int): Int {
        val largestSide = maxOf(options.outWidth, options.outHeight)
        var sample = 1
        while (largestSide / (sample * 2) >= maxDimension) sample *= 2
        return sample
    }

    /** Builds the ExoPlayer on the Telegram streaming DataSource and starts. */
    private fun preparePlayer(fileEntryId: Long) {
        player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, dataSourceFactory)),
            )
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _isBuffering.value = !isPlaying && playbackState == Player.STATE_BUFFERING
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _isBuffering.value = playbackState == Player.STATE_BUFFERING
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        _state.value = _state.value.copy(isError = true)
                    }
                })
                setMediaItem(MediaItem.fromUri("teledisco://file/$fileEntryId"))
                prepare()
                playWhenReady = true
            }
    }

    override fun onCleared() {
        player?.release()
        player = null
        super.onCleared()
    }

    companion object {
        private const val MAX_IMAGE_DIMENSION = 2048
    }
}
