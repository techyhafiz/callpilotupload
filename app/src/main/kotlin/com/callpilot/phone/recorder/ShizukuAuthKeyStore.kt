package com.callpilot.phone.recorder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the Shizuku "auth key for intents" (encrypted via Android Keystore AES-GCM when available)
 * and whether the user enabled call recording.
 */
object ShizukuAuthKeyStore {
    private const val PREFS_NAME = "shizuku_recorder_prefs"
    private const val KEY_AUTH = "shizuku_auth_key"
    private const val KEY_ALLOW_RECORDING = "allow_record_calls"
    private const val KEY_AUTH_VERIFIED = "shizuku_auth_key_verified"

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "phonexa_shizuku_auth_key_aes"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENCRYPTED_PREFIX = "v1:"
    private const val GCM_TAG_BITS = 128

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAuthKey(context: Context): String {
        val raw = prefs(context).getString(KEY_AUTH, "").orEmpty()
        if (raw.isBlank()) return ""
        if (!raw.startsWith(ENCRYPTED_PREFIX)) return raw
        return decrypt(raw.removePrefix(ENCRYPTED_PREFIX)) ?: ""
    }

    fun setAuthKey(context: Context, key: String) {
        val stored = if (key.isBlank()) {
            ""
        } else {
            encrypt(key)?.let { "$ENCRYPTED_PREFIX$it" } ?: key
        }
        prefs(context).edit().putString(KEY_AUTH, stored).apply()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@runCatching it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
    }.getOrNull()

    private fun encrypt(plaintext: String): String? = runCatching {
        val key = getOrCreateKey() ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        "$ivB64:$ctB64"
    }.getOrNull()

    private fun decrypt(payload: String): String? = runCatching {
        val parts = payload.split(':', limit = 2)
        if (parts.size != 2) return@runCatching null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val key = ks.getKey(KEY_ALIAS, null) as? SecretKey ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    /** True once Shizuku was actually started with the saved key (a running Shizuku cannot verify it). */
    fun isAuthKeyVerified(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTH_VERIFIED, false)

    fun setAuthKeyVerified(context: Context, verified: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTH_VERIFIED, verified).apply()
    }

    /** Set only after the user acknowledged the legal notice and the connection test succeeded */
    fun isRecordingAllowed(context: Context): Boolean = prefs(context).getBoolean(KEY_ALLOW_RECORDING, false)

    fun setRecordingAllowed(context: Context, allowed: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALLOW_RECORDING, allowed).apply()
    }
}
