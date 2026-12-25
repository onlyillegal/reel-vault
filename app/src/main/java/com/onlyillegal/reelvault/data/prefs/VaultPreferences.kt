package com.onlyillegal.reelvault.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "vault_prefs")

data class VaultSettings(
    // Security (fingerprint required by default for locked section)
    val biometricEnabled: Boolean = true,
    val autoLockOnStop: Boolean = true,
    val alwaysSecureWindow: Boolean = false,
    // Display & AMOLED contrast
    val pureBlackAmoled: Boolean = true,
    val highContrastBorders: Boolean = false,
    // Liquid Glass appearance
    val glassBlurRadius: Float = 24f,
    val dockOpacity: Float = 0.85f,
    val dockWidthPercent: Int = 80, // 72, 80, 90
    // Navigation & Grid
    val defaultLaunchTab: String = "SFW", // SFW (Main Vault) or ADD (never NSFW)
    val gridColumns: Int = 3, // 2, 3, 4
    val showGridBadges: Boolean = true,
    // Playback & Gestures
    val autoNext: Boolean = false,
    val startMuted: Boolean = false,
    val pinchToZoomEnabled: Boolean = true,
    val holdRight2xEnabled: Boolean = true,
    val doubleTapFavoriteEnabled: Boolean = true,
    val tapToMuteEnabled: Boolean = true,
    // Extractor & Cookies
    val cookiesEnabled: Boolean = true,
    val ytDlpVersion: String = "bundled",
    val lastExtractorUpdateMs: Long = 0L
)

class VaultPreferences(private val context: Context) {

    private object Keys {
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_ON_STOP = booleanPreferencesKey("auto_lock_on_stop")
        val ALWAYS_SECURE_WINDOW = booleanPreferencesKey("always_secure_window")

        val PURE_BLACK_AMOLED = booleanPreferencesKey("pure_black_amoled")
        val HIGH_CONTRAST_BORDERS = booleanPreferencesKey("high_contrast_borders")

        val GLASS_BLUR_RADIUS = floatPreferencesKey("glass_blur_radius")
        val DOCK_OPACITY = floatPreferencesKey("dock_opacity")
        val DOCK_WIDTH_PERCENT = intPreferencesKey("dock_width_percent")

        val DEFAULT_LAUNCH_TAB = stringPreferencesKey("default_launch_tab")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val SHOW_GRID_BADGES = booleanPreferencesKey("show_grid_badges")

        val AUTO_NEXT = booleanPreferencesKey("auto_next")
        val START_MUTED = booleanPreferencesKey("start_muted")
        val PINCH_TO_ZOOM = booleanPreferencesKey("pinch_to_zoom")
        val HOLD_RIGHT_2X = booleanPreferencesKey("hold_right_2x")
        val DOUBLE_TAP_FAVORITE = booleanPreferencesKey("double_tap_favorite")
        val TAP_TO_MUTE = booleanPreferencesKey("tap_to_mute")

        val COOKIES_ENABLED = booleanPreferencesKey("cookies_enabled")
        val YT_DLP_VERSION = stringPreferencesKey("yt_dlp_version")
        val LAST_EXTRACTOR_UPDATE = longPreferencesKey("last_extractor_update")
    }

    val settingsFlow: Flow<VaultSettings> = context.vaultDataStore.data.map { prefs ->
        VaultSettings(
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: true,
            autoLockOnStop = prefs[Keys.AUTO_LOCK_ON_STOP] ?: true,
            alwaysSecureWindow = prefs[Keys.ALWAYS_SECURE_WINDOW] ?: false,

            pureBlackAmoled = prefs[Keys.PURE_BLACK_AMOLED] ?: true,
            highContrastBorders = prefs[Keys.HIGH_CONTRAST_BORDERS] ?: false,

            glassBlurRadius = (prefs[Keys.GLASS_BLUR_RADIUS] ?: 24f).coerceIn(0f, 40f),
            dockOpacity = (prefs[Keys.DOCK_OPACITY] ?: 0.85f).coerceIn(0.45f, 0.96f),
            dockWidthPercent = (prefs[Keys.DOCK_WIDTH_PERCENT] ?: 80).coerceIn(72, 92),

            defaultLaunchTab = when (prefs[Keys.DEFAULT_LAUNCH_TAB]) {
                "ADD" -> "ADD"
                else -> "SFW"
            },
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 3).coerceIn(2, 4),
            showGridBadges = prefs[Keys.SHOW_GRID_BADGES] ?: true,

            autoNext = prefs[Keys.AUTO_NEXT] ?: false,
            startMuted = prefs[Keys.START_MUTED] ?: false,
            pinchToZoomEnabled = prefs[Keys.PINCH_TO_ZOOM] ?: true,
            holdRight2xEnabled = prefs[Keys.HOLD_RIGHT_2X] ?: true,
            doubleTapFavoriteEnabled = prefs[Keys.DOUBLE_TAP_FAVORITE] ?: true,
            tapToMuteEnabled = prefs[Keys.TAP_TO_MUTE] ?: true,

            cookiesEnabled = prefs[Keys.COOKIES_ENABLED] ?: true,
            ytDlpVersion = prefs[Keys.YT_DLP_VERSION] ?: "bundled",
            lastExtractorUpdateMs = prefs[Keys.LAST_EXTRACTOR_UPDATE] ?: 0L
        )
    }

    suspend fun setBiometricEnabled(enabled: Boolean) = edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    suspend fun setAutoLockOnStop(enabled: Boolean) = edit { it[Keys.AUTO_LOCK_ON_STOP] = enabled }
    suspend fun setAlwaysSecureWindow(enabled: Boolean) = edit { it[Keys.ALWAYS_SECURE_WINDOW] = enabled }

    suspend fun setPureBlackAmoled(enabled: Boolean) = edit { it[Keys.PURE_BLACK_AMOLED] = enabled }
    suspend fun setHighContrastBorders(enabled: Boolean) = edit { it[Keys.HIGH_CONTRAST_BORDERS] = enabled }

    suspend fun setGlassBlurRadius(radius: Float) = edit { it[Keys.GLASS_BLUR_RADIUS] = radius.coerceIn(0f, 40f) }
    suspend fun setDockOpacity(opacity: Float) = edit { it[Keys.DOCK_OPACITY] = opacity.coerceIn(0.45f, 0.96f) }
    suspend fun setDockWidthPercent(pct: Int) = edit { it[Keys.DOCK_WIDTH_PERCENT] = pct.coerceIn(72, 92) }

    suspend fun setDefaultLaunchTab(tab: String) = edit {
        it[Keys.DEFAULT_LAUNCH_TAB] = if (tab == "ADD") "ADD" else "SFW"
    }
    suspend fun setGridColumns(cols: Int) = edit { it[Keys.GRID_COLUMNS] = cols.coerceIn(2, 4) }
    suspend fun setShowGridBadges(show: Boolean) = edit { it[Keys.SHOW_GRID_BADGES] = show }

    suspend fun setAutoNext(autoNext: Boolean) = edit { it[Keys.AUTO_NEXT] = autoNext }
    suspend fun setStartMuted(muted: Boolean) = edit { it[Keys.START_MUTED] = muted }
    suspend fun setPinchToZoomEnabled(enabled: Boolean) = edit { it[Keys.PINCH_TO_ZOOM] = enabled }
    suspend fun setHoldRight2xEnabled(enabled: Boolean) = edit { it[Keys.HOLD_RIGHT_2X] = enabled }
    suspend fun setDoubleTapFavoriteEnabled(enabled: Boolean) = edit { it[Keys.DOUBLE_TAP_FAVORITE] = enabled }
    suspend fun setTapToMuteEnabled(enabled: Boolean) = edit { it[Keys.TAP_TO_MUTE] = enabled }

    suspend fun setCookiesEnabled(enabled: Boolean) = edit { it[Keys.COOKIES_ENABLED] = enabled }

    suspend fun recordExtractorUpdate(version: String) = edit {
        it[Keys.YT_DLP_VERSION] = version
        it[Keys.LAST_EXTRACTOR_UPDATE] = System.currentTimeMillis()
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.vaultDataStore.edit(block)
    }
}
