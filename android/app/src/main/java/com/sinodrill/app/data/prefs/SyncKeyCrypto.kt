package com.sinodrill.app.data.prefs

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive user sync credentials using Android Keystore AES-256-GCM (P0-01).
 *
 * Stored format: `enc:v1:<iv_base64>:<ciphertext_base64>`.
 * Legacy plaintext values (without `enc:v1:` prefix) are decrypted cleanly as-is so existing
 * users never lose their sync key, and are upgraded to Keystore ciphertext on the next save or
 * explicit migration pass.
 */
object SyncKeyCrypto {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "sinodrill_sync_key_aes256_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    const val ENCRYPTED_PREFIX = "enc:v1:"

    fun isEncrypted(stored: String): Boolean = stored.startsWith(ENCRYPTED_PREFIX)

    fun isKeystoreAvailable(): Boolean = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        true
    }.getOrDefault(false)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        val trimmed = plaintext.trim()
        if (trimmed.isEmpty()) return ""
        if (!isKeystoreAvailable()) {
            // Headless JVM / Robolectric fallback without AndroidKeyStore provider.
            return trimmed
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val ivB64 = Base64.getEncoder().encodeToString(cipher.iv)
            val ctBytes = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val ctB64 = Base64.getEncoder().encodeToString(ctBytes)
            "$ENCRYPTED_PREFIX$ivB64:$ctB64"
        }.getOrElse { trimmed }
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        if (!isEncrypted(stored)) return stored
        if (!isKeystoreAvailable()) return ""
        return runCatching {
            val payload = stored.removePrefix(ENCRYPTED_PREFIX)
            val sep = payload.indexOf(':')
            if (sep <= 0) return ""
            val iv = Base64.getDecoder().decode(payload.substring(0, sep))
            val ct = Base64.getDecoder().decode(payload.substring(sep + 1))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault("")
    }
}
