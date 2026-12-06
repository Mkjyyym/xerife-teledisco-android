package tech.xerife.teledisco.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.xerife.teledisco.data.prefs.AppSettings
import tech.xerife.teledisco.data.prefs.SettingsRepository
import tech.xerife.teledisco.data.prefs.SyncInterval
import tech.xerife.teledisco.data.prefs.ThemeMode
import tech.xerife.teledisco.data.repo.TeleDiscoRepository
import tech.xerife.teledisco.security.EncryptedCredentialsStore
import tech.xerife.teledisco.security.StoredCredentials
import javax.inject.Inject

/**
 * Settings state: live preferences from DataStore, cache metering, and the
 * encrypted-credentials reveal / wipe flows.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: TeleDiscoRepository,
    private val settingsRepository: SettingsRepository,
    private val credentialsStore: EncryptedCredentialsStore,
) : ViewModel() {

    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _cacheUsageBytes = MutableStateFlow(0L)
    val cacheUsageBytes: StateFlow<Long> = _cacheUsageBytes.asStateFlow()

    /** Masked preview without decryption cost: `1234567 ••••••••3f9a2b`. */
    private val _maskedPreview = MutableStateFlow(credentialsStore.maskedPreview())
    val maskedPreview: StateFlow<String?> = _maskedPreview.asStateFlow()

    /** Fully decrypted credentials shown ONLY while the user asked to reveal. */
    private val _revealedCredentials = MutableStateFlow<StoredCredentials?>(null)
    val revealedCredentials: StateFlow<StoredCredentials?> = _revealedCredentials.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<Int?>(null)
    val snackbarMessage: StateFlow<Int?> = _snackbarMessage.asStateFlow()

    init {
        refreshCacheUsage()
    }

    fun refreshCacheUsage() {
        viewModelScope.launch {
            _cacheUsageBytes.value = repository.cacheUsageBytes()
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    // ------------------------------------------------------------ preferences

    fun setCacheLimitGb(gb: Int) {
        viewModelScope.launch {
            settingsRepository.setCacheLimitGb(gb)
            _snackbarMessage.value = tech.xerife.teledisco.R.string.settings_saved
        }
    }

    fun setSyncInterval(interval: SyncInterval) {
        viewModelScope.launch {
            settingsRepository.setSyncInterval(interval)
            repository.reschedulePeriodicSync()
            _snackbarMessage.value = tech.xerife.teledisco.R.string.settings_saved
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnly(enabled)
            repository.reschedulePeriodicSync()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    // ------------------------------------------------------------------ cache

    fun clearCache() {
        viewModelScope.launch {
            repository.clearCache()
            refreshCacheUsage()
            _snackbarMessage.value = tech.xerife.teledisco.R.string.settings_cache_cleared
        }
    }

    // ----------------------------------------------------------- credentials

    /** Decrypts the credentials into memory for display until hidden again. */
    fun revealCredentials() {
        _revealedCredentials.value = credentialsStore.loadCredentials()
    }

    fun hideCredentials() {
        _revealedCredentials.value = null
    }

    /**
     * Full wipe (credentials + local session + index) then back to the auth
     * wizard. Files already stored in Telegram channels remain untouched.
     */
    fun wipeSession(onWiped: () -> Unit) {
        viewModelScope.launch {
            repository.wipeSession()
            _maskedPreview.value = null
            _revealedCredentials.value = null
            onWiped()
        }
    }
}
