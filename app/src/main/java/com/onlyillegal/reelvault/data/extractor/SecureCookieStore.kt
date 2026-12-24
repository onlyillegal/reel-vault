package com.onlyillegal.reelvault.data.extractor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists user-added session cookies encrypted with an Android Keystore AES-256-GCM key
 * inside app-private SharedPreferences so cookies survive restarts and yt-dlp runs without
 * ever requiring repeated re-entry or risking corruption.
 */
class SecureCookieStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveCookies(rawNetscapeCookies: String) {
        val clean = rawNetscapeCookies.trim()
        if (clean.isEmpty()) return

        val existing = getCookies()
        val newRows = parseNetscapeRows(clean)
        val toSave = if (newRows.isEmpty()) {
            if (!existing.isNullOrBlank()) return
            clean
        } else {
            val merged = LinkedHashMap<Triple<String, String, String>, String>()
            if (!existing.isNullOrBlank()) {
                merged.putAll(parseNetscapeRows(existing))
            }
            merged.putAll(newRows)
            "# Netscape HTTP Cookie File\n" + merged.values.joinToString("\n") + "\n"
        }

        val encrypted = encrypt(toSave)
        prefs.edit()
            .putString(KEY_COOKIES_ENC, encrypted)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun parseNetscapeRows(raw: String): LinkedHashMap<Triple<String, String, String>, String> {
        val rows = LinkedHashMap<Triple<String, String, String>, String>()
        raw.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split('\t')
            if (parts.size >= 7) {
                val key = Triple(
                    parts[0].trim().lowercase().trimStart('.'),
                    parts[2].trim(),
                    parts[5].trim()
                )
                rows[key] = trimmed
            }
        }
        return rows
    }

    fun getCookies(): String? {
        val encrypted = prefs.getString(KEY_COOKIES_ENC, null) ?: return null
        return runCatching { decrypt(encrypted) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun hasCookies(): Boolean = !getCookies().isNullOrBlank()

    fun clearCookies() {
        prefs.edit().remove(KEY_COOKIES_ENC).remove(KEY_UPDATED_AT).apply()
    }

    /**
     * One-time migration from legacy plaintext cookies file if encrypted store is empty.
     * Does not alter VaultStorageManager's gallery-invisible storage structure.
     */
    fun migrateFromLegacyFileIfNeeded(legacyFile: File) {
        if (hasCookies()) return
        if (legacyFile.exists() && legacyFile.length() > 10L) {
            runCatching { legacyFile.readText() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { saveCookies(it) }
        }
    }

    /**
     * Materializes a fresh per-job temporary copy for yt-dlp / extractors so the encrypted
     * master cookies can never be mutated or corrupted by external tools.
     */
    fun writeTempCookieCopy(targetDir: File, taskId: String): File? {
        val raw = getCookies() ?: return null
        return runCatching {
            targetDir.mkdirs()
            File(targetDir, "cookies_secure_${taskId}.txt").apply {
                writeText(raw + "\n")
            }
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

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
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS_NAME = "reel_vault_secure_cookies"
        private const val KEY_COOKIES_ENC = "cookies_aes_gcm"
        private const val KEY_UPDATED_AT = "cookies_updated_at"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "reel_vault_cookie_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
