package tech.xerife.teledisco.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Field-level encryption built directly on the hardware-backed Android Keystore.
 *
 * A single AES-256-GCM master key (alias [MASTER_KEY_ALIAS]) is generated inside the
 * Android Keystore the first time it is needed; the key material never leaves the
 * secure hardware. Every `encrypt` call produces a fresh random 96-bit IV which is
 * prepended to the ciphertext before Base64 encoding, so identical plaintexts never
 * produce identical ciphertexts on disk.
 *
 * Used by [EncryptedCredentialsStore] to guarantee that `api_id`, `api_hash` and the
 * session phone number are never persisted in plaintext.
 */
@Singleton
class CryptoManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val random = SecureRandom()

    private val masterKey: SecretKey by lazy { obtainOrCreateMasterKey() }

    /** Encrypts [plain] and returns "base64(iv) + ':' + base64(ciphertext)". */
    fun encryptToBase64(plain: String): String = encryptToBase64(plain.encodeToByteArray())

    /** ByteArray variant of [encryptToBase64]. */
    fun encryptToBase64(plainBytes: ByteArray): String {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES)
        random.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val cipherText = cipher.doFinal(plainBytes)
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    /** Decrypts a payload produced by [encryptToBase64]. */
    fun decryptFromBase64(payload: String): String =
        decryptFromBase64Bytes(payload).decodeToString()

    /** ByteArray variant of [decryptFromBase64]. */
    fun decryptFromBase64Bytes(payload: String): ByteArray {
        val separator = payload.indexOf(':')
        require(separator > 0) { "Malformed encrypted payload" }
        val iv = Base64.decode(payload.substring(0, separator), Base64.NO_WRAP)
        val cipherText = Base64.decode(payload.substring(separator + 1), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(cipherText)
    }

    /**
     * Deletes the Keystore master key. Called on "wipe & logout" so previously
     * stored ciphertexts become permanently undecryptable.
     */
    fun wipeKeys() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
            keyStore.deleteEntry(MASTER_KEY_ALIAS)
        }
    }

    private fun obtainOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(KEY_SIZE_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(false) // IV is supplied manually per record
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "xerife_teledisco_master_aes256gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_IV_LENGTH_BYTES = 12
    }
}
