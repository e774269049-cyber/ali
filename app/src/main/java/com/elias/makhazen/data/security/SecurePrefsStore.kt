package com.elias.makhazen.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Encrypted local store for Gemini API Key and sensitive-action password hash.
 * Never included in backups or exported logs.
 */
class SecurePrefsStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "makhazen_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty()

    fun setGeminiApiKey(key: String) {
        prefs.edit().putString(KEY_GEMINI_API_KEY, key.trim()).apply()
    }

    fun hasPassword(): Boolean {
        return !prefs.getString(KEY_PASSWORD_HASH, null).isNullOrEmpty()
    }

    fun setPassword(rawPassword: String) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val hash = pbkdf2(rawPassword, salt)
        prefs.edit()
            .putString(KEY_PASSWORD_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_PASSWORD_HASH, Base64.getEncoder().encodeToString(hash))
            .apply()
    }

    fun verifyPassword(candidate: String): Boolean {
        val saltB64 = prefs.getString(KEY_PASSWORD_SALT, null) ?: return false
        val hashB64 = prefs.getString(KEY_PASSWORD_HASH, null) ?: return false
        val salt = Base64.getDecoder().decode(saltB64)
        val expected = Base64.getDecoder().decode(hashB64)
        val actual = pbkdf2(candidate, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun pbkdf2(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 31_000, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return skf.generateSecret(spec).encoded
    }

    companion object {
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_PASSWORD_HASH = "sensitive_password_hash"
        private const val KEY_PASSWORD_SALT = "sensitive_password_salt"
    }
}
