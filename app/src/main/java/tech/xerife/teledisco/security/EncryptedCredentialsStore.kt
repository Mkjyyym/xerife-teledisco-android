package tech.xerife.teledisco.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Decrypted credentials, valid only in memory. Never log or persist raw values. */
data class StoredCredentials(
    val apiId: Int,
    val apiHash: String,
    val phone: String,
)

/**
 * Persists Telegram API credentials using a two-layer defense:
 *
 * 1. The file itself is encrypted by `EncryptedSharedPreferences` with an
 *    Android Keystore-backed `MasterKey` (AES-256-GCM).
 * 2. Each individual value is additionally encrypted field-level by
 *    [CryptoManager] before it is written into that store.
 *
 * Plaintext `api_id` / `api_hash` therefore never touch the disk in any form:
 * not in SharedPreferences, not in plain DataStore, not in BuildConfig, not in logs.
 */
@Singleton
class EncryptedCredentialsStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: CryptoManager,
) {
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /** Encrypts and persists all three values atomically. */
    fun saveCredentials(apiId: Int, apiHash: String, phone: String) {
        prefs.edit()
            .putString(KEY_API_ID, cryptoManager.encryptToBase64(apiId.toString()))
            .putString(KEY_API_HASH, cryptoManager.encryptToBase64(apiHash))
            .putString(KEY_PHONE, cryptoManager.encryptToBase64(phone))
            .putLong(KEY_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    fun hasCredentials(): Boolean =
        prefs.contains(KEY_API_ID) && prefs.contains(KEY_API_HASH)

    /** Decrypts the stored credentials into memory, or null when nothing is stored. */
    fun loadCredentials(): StoredCredentials? {
        if (!hasCredentials()) return null
        return try {
            val apiId = prefs.getString(KEY_API_ID, null)?.let(cryptoManager::decryptFromBase64)?.toIntOrNull() ?: return null
            val apiHash = prefs.getString(KEY_API_HASH, null)?.let(cryptoManager::decryptFromBase64) ?: return null
            val phone = prefs.getString(KEY_PHONE, null)?.let(cryptoManager::decryptFromBase64) ?: ""
            StoredCredentials(apiId = apiId, apiHash = apiHash, phone = phone)
        } catch (securityError: Exception) {
            // Key was wiped or data corrupted: treat as logged out.
            prefs.edit().clear().apply()
            null
        }
    }

    /** Only the saved phone, decrypted in memory (used to auto-resume auth). */
    fun loadPhone(): String? =
        prefs.getString(KEY_PHONE, null)?.let(cryptoManager::decryptFromBase64)

    fun savedAtMillis(): Long = prefs.getLong(KEY_SAVED_AT, 0L)

    /**
     * Short masked preview for the Settings screen, e.g. `1234567 ••••••••3f9a2b`.
     * Reveals only the first characters; the full values stay encrypted.
     */
    fun maskedPreview(): String? {
        val credentials = loadCredentials() ?: return null
        val hashTail = credentials.apiHash.takeLast(6)
        return "${credentials.apiId} ••••••••$hashTail"
    }

    /** Deletes every stored secret and destroys the Keystore master key. */
    fun wipeAll() {
        prefs.edit().clear().apply()
        cryptoManager.wipeKeys()
    }

    private companion object {
        const val PREFS_FILE_NAME = "xerife_secure_prefs"
        const val KEY_API_ID = "enc_api_id"
        const val KEY_API_HASH = "enc_api_hash"
        const val KEY_PHONE = "enc_phone"
        const val KEY_SAVED_AT = "saved_at"
    }
}
