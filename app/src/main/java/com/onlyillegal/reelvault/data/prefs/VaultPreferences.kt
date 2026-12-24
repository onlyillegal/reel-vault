package com.onlyillegal.reelvault.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "vault_prefs")

data class VaultSettings(
    val biometricEnabled: Boolean = false,
    val autoNext: Boolean = false,
    val startMuted: Boolean = false,
    val cookiesEnabled: Boolean = true,
    val ytDlpVersion: String = "bundled",
    val lastExtractorUpdateMs: Long = 0L
)

class VaultPreferences(private val context: Context) {

    private object Keys {
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_NEXT = booleanPreferencesKey("auto_next")
        val START_MUTED = booleanPreferencesKey("start_muted")
        val COOKIES_ENABLED = booleanPreferencesKey("cookies_enabled")
        val YT_DLP_VERSION = stringPreferencesKey("yt_dlp_version")
        val LAST_EXTRACTOR_UPDATE = longPreferencesKey("last_extractor_update")
    }

    val settingsFlow: Flow<VaultSettings> = context.vaultDataStore.data.map { prefs ->
        VaultSettings(
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            autoNext = prefs[Keys.AUTO_NEXT] ?: false,
            startMuted = prefs[Keys.START_MUTED] ?: false,
            cookiesEnabled = prefs[Keys.COOKIES_ENABLED] ?: true,
            ytDlpVersion = prefs[Keys.YT_DLP_VERSION] ?: "bundled",
            lastExtractorUpdateMs = prefs[Keys.LAST_EXTRACTOR_UPDATE] ?: 0L
        )
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.vaultDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAutoNext(autoNext: Boolean) {
        context.vaultDataStore.edit { it[Keys.AUTO_NEXT] = autoNext }
    }

    suspend fun setStartMuted(muted: Boolean) {
        context.vaultDataStore.edit { it[Keys.START_MUTED] = muted }
    }

    suspend fun setCookiesEnabled(enabled: Boolean) {
        context.vaultDataStore.edit { it[Keys.COOKIES_ENABLED] = enabled }
    }

    suspend fun recordExtractorUpdate(version: String) {
        context.vaultDataStore.edit {
            it[Keys.YT_DLP_VERSION] = version
            it[Keys.LAST_EXTRACTOR_UPDATE] = System.currentTimeMillis()
        }
    }
}
