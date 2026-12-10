package app.gymlog.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the Anthropic API key with an AES-256-GCM key that never leaves Android Keystore.
 * Only the ciphertext is stored in SharedPreferences; the key is not included in backups
 * (Keystore keys are device-bound), so a restored backup simply asks for the key again.
 */
class SecureStore(private val prefs: AppPrefs) {

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    val hasApiKey: Boolean get() = prefs.apiKeyCipher != null

    fun saveApiKey(key: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = cipher.doFinal(key.trim().toByteArray(Charsets.UTF_8))
        prefs.apiKeyCipher = Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
    }

    /** Null when no key is saved, or when it can't be decrypted (e.g. restored onto another phone). */
    fun apiKey(): String? {
        val stored = prefs.apiKeyCipher ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, IV_LEN)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(bytes, IV_LEN, bytes.size - IV_LEN), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clearApiKey() {
        prefs.apiKeyCipher = null
    }

    /** "sk-ant-…a1b2" so the user can tell which key is saved without showing it. */
    fun maskedKey(): String? = apiKey()?.let { k -> if (k.length > 12) k.take(7) + "…" + k.takeLast(4) else "saved" }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "gymlog_api_key"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
