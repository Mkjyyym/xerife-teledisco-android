package tech.xerife.teledisco.ui.explorer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.VirtualFolderEntity
import tech.xerife.teledisco.data.prefs.AppSettings
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.data.prefs.ViewMode
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import javax.inject.Inject

/** ViewModel of the file explorer screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExplorerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: TeleDiscoRepository,
    private val settingsRepository: SettingsRepository,
    private val transferEngine: tech.xerife.teledisco.engine.TransferEngine,
) : ViewModel() {

    val folders: StateFlow<List<VirtualFolderEntity>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedFolderId = MutableStateFlow<Long?>(null)
    val selectedFolderId: StateFlow<Long?> = _selectedFolderId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Files of the selected folder, filtered by the live search query. */
    val files: StateFlow<List<FileEntryEntity>> = combine(
        _selectedFolderId.flatMapLatest { folderId ->
            if (folderId == null) {
                repository.observeAllFiles()
            } else {
                repository.observeFiles(folderId)
            }
        },
        _searchQuery,
    ) { list, query ->
        if (query.isBlank()) {
            list
        } else {
            list.filter { it.displayName.contains(query.trim(), ignoreCase = true) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isRefreshing = MutableStateFlow(false)

    init {
        // Default to the root folder once folders load.
        viewModelScope.launch {
            folders.collect { list ->
                if (_selectedFolderId.value == null && list.isNotEmpty()) {
                    _selectedFolderId.value = (list.firstOrNull { it.isRoot } ?: list.first()).id
                }
            }
        }
    }

    fun selectFolder(folderId: Long) {
        _selectedFolderId.value = folderId
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setViewMode(mode: ViewMode) {
        viewModelScope.launch {
            settingsRepository.setViewMode(mode)
        }
    }

    fun uploadFile(uri: Uri) {
        val folderId = _selectedFolderId.value ?: return
        viewModelScope.launch {
            repository.uploadFromUri(folderId, uri, resolveDisplayName(uri))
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

    fun deleteFile(fileEntryId: Long) {
        viewModelScope.launch {
            repository.deleteFile(fileEntryId)
        }
    }

    fun renameFile(fileEntryId: Long, newName: String) {
        viewModelScope.launch {
            repository.renameFile(fileEntryId, newName)
        }
    }

    fun moveFile(fileEntryId: Long, targetFolderId: Long) {
        viewModelScope.launch {
            repository.moveFile(fileEntryId, targetFolderId)
        }
    }

    /** Manual refresh = enqueue an immediate Telegram sync. */
    fun refresh() {
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                repository.syncNow()
            } finally {
                // Give WorkManager a moment so the indicator feels natural.
                kotlinx.coroutines.delay(1200)
                isRefreshing.value = false
            }
        }
    }

    fun downloadNow(fileEntryId: Long) {
        viewModelScope.launch {
            transferEngine.downloadToCache(fileEntryId)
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
