package tech.xerife.teledisco.ui.home

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.VirtualFolderEntity
import tech.xerife.teledisco.data.prefs.AppSettings
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.engine.TransferBus
import javax.inject.Inject

/** ViewModel of the dashboard/home screen. */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: TeleDiscoRepository,
    private val transferBus: TransferBus,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    val fileCount: StateFlow<Int> = repository.observeFileCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val folderCount: StateFlow<Int> = repository.observeFolderCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val totalBytes: StateFlow<Long> = repository.observeTotalBytes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val recentFiles: StateFlow<List<FileEntryEntity>> = repository.observeRecentFiles(limit = 12)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeTransfers: StateFlow<List<tech.xerife.teledisco.engine.TransferUiState>> =
        transferBus.transfers
            .map { list -> list.filter { it.state in TransferBus.ACTIVE_STATES } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val folders: StateFlow<List<VirtualFolderEntity>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _cacheUsageBytes = MutableStateFlow(0L)
    val cacheUsageBytes: StateFlow<Long> = _cacheUsageBytes.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    init {
        refreshCacheUsage()
    }

    fun refreshCacheUsage() {
        viewModelScope.launch {
            _cacheUsageBytes.value = repository.cacheUsageBytes()
        }
    }

    /** Uploads the picked document into the root folder (or first folder). */
    fun uploadFile(uri: Uri) {
        viewModelScope.launch {
            _isUploading.value = true
            try {
                val target = folders.value.firstOrNull { it.isRoot }
                    ?: folders.value.firstOrNull()
                    ?: repository.createFolder("ملفاتي")
                repository.uploadFromUri(target.id, uri, resolveDisplayName(uri))
                refreshCacheUsage()
            } finally {
                _isUploading.value = false
            }
        }
    }

    fun createFolder(name: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                repository.createFolder(name)
                onResult(true)
            } catch (error: Exception) {
                onResult(false)
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            repository.syncNow()
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: "ملف"
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            } ?: "ملف_${System.currentTimeMillis()}"
    }
}
