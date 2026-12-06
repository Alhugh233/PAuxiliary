package com.pixiv.pauxv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the GitHub token outside the normal module preferences, encrypted
 * with a per-install Android Keystore key. The token is never written to the
 * sync payload or to logs.
 */
internal object CloudTokenStore {
    private const val TAG = "PAuxiliary"
    private const val PREFS = "pauxv_cloud_secret"
    private const val KEY_TOKEN = "github_token"
    private const val KEY_ALIAS = "pauxv_cloud_token"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasToken(context: Context): Boolean {
        val raw = prefs(context).getString(KEY_TOKEN, null)
        return !raw.isNullOrBlank()
    }

    fun save(context: Context, token: String): Boolean {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            clear(context)
            return true
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val blob = ByteBuffer.allocate(4 + iv.size + encrypted.size)
                .putInt(iv.size)
                .put(iv)
                .put(encrypted)
                .array()
            prefs(context).edit()
                .putString(KEY_TOKEN, Base64.encodeToString(blob, Base64.NO_WRAP))
                .apply()
            true
        }.onFailure {
            Log.e(TAG, "Cloud: token encrypt failed: ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    fun load(context: Context): String? {
        val raw = prefs(context).getString(KEY_TOKEN, null) ?: return null
        return runCatching {
            val blob = Base64.decode(raw, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(blob)
            val ivLength = buffer.int
            if (ivLength != IV_BYTES || ivLength > blob.size) return null
            val iv = ByteArray(ivLength).also { buffer.get(it) }
            val encrypted = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Cloud: token decrypt failed: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_TOKEN).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.secretKey
            ?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
