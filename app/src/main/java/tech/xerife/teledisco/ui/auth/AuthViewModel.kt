package tech.xerife.teledisco.ui.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.xerife.teledisco.R
import tech.xerife.teledisco.security.EncryptedCredentialsStore
import tech.xerife.teledisco.tdlib.TdLibClientManager
import javax.inject.Inject

/**
 * Drives the multi-step auth wizard and the auto-resume flow.
 * Credentials are encrypted through [EncryptedCredentialsStore] before they ever
 * touch the disk, then handed to TDLib for the actual handshake.
 */
@HiltViewModel
class AuthViewModel @Inject constructor(
    private val tdManager: TdLibClientManager,
    private val credentialsStore: EncryptedCredentialsStore,
) : ViewModel() {

    val authState: StateFlow<tech.xerife.teledisco.tdlib.AuthState> = tdManager.authState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tdManager.authState.value)

    private val _errorMessage = MutableStateFlow<Int?>(null)

    /** Validation / TDLib error string resource for the current step (null = none). */
    val errorMessage: StateFlow<Int?> = _errorMessage.asStateFlow()

    val hasStoredCredentials: Boolean
        get() = credentialsStore.hasCredentials()

    init {
        // Kick the client so a stored session resumes immediately.
        tdManager.ensureClientStarted()
        viewModelScope.launch {
            tdManager.errors.collect { error ->
                _errorMessage.value = if (error.isFloodWait) {
                    R.string.sync_flood_wait
                } else {
                    R.string.auth_error_generic
                }
            }
        }
    }

    /** Validates and persists credentials, then starts the TDLib handshake. */
    fun submitCredentials(apiIdText: String, apiHash: String, dialCode: String, localPhone: String) {
        val apiId = apiIdText.trim().toIntOrNull()
        val validationError = when {
            apiId == null || apiId <= 0 -> R.string.auth_error_invalid_api_id
            apiHash.length != 32 || apiHash.any { it.lowercaseChar() !in HEX_DIGITS } ->
                R.string.auth_error_invalid_api_hash
            else -> null
        }
        if (validationError != null) {
            _errorMessage.value = validationError
            return
        }
        val digits = localPhone.filter { it.isDigit() }
        if (digits.length < 6) {
            _errorMessage.value = R.string.auth_error_invalid_phone
            return
        }
        _errorMessage.value = null
        val hash = apiHash.trim().lowercase()
        val phone = dialCode + digits
        val validApiId = apiId ?: return
        viewModelScope.launch {
            credentialsStore.saveCredentials(validApiId, hash, phone)
            tdManager.provideCredentials(validApiId, hash, phone)
        }
    }

    /** Phone re-entry when TDLib reaches `WaitPhoneNumber` mid-session. */
    fun submitPhone(dialCode: String, localPhone: String) {
        val digits = localPhone.filter { it.isDigit() }
        if (digits.length < 6) {
            _errorMessage.value = R.string.auth_error_invalid_phone
            return
        }
        _errorMessage.value = null
        tdManager.submitPhoneNumber(dialCode + digits)
    }

    fun submitCode(code: String) {
        if (code.length < MIN_CODE_LENGTH) {
            _errorMessage.value = R.string.auth_error_generic
            return
        }
        _errorMessage.value = null
        tdManager.submitCode(code)
    }

    fun submitPassword(password: String) {
        if (password.isBlank()) return
        _errorMessage.value = null
        tdManager.submitPassword(password)
    }

    fun resendCode() {
        _errorMessage.value = null
        tdManager.resendCode()
    }

    fun clearError() {
        _errorMessage.value = null
    }

    companion object {
        const val MIN_CODE_LENGTH = 5
        private const val HEX_DIGITS = "0123456789abcdef"
    }
}

/** Convenience annotation holder for error resource ids. */
@Retention(AnnotationRetention.SOURCE)
annotation class AuthErrorRes
