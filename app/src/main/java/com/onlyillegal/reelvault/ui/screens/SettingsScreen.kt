package com.onlyillegal.reelvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.prefs.VaultSettings
import com.onlyillegal.reelvault.data.storage.StorageUsage
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: VaultSettings,
    storageUsage: StorageUsage?,
    hasCookies: Boolean,
    savedCookieDomains: List<String>,
    isUpdatingExtractor: Boolean,
    extractorStatus: String?,
    onUpdateExtractor: () -> Unit,
    onResetBinariesAndUpdate: () -> Unit,
    onOpenCookieLogin: () -> Unit,
    onImportRawCookies: (String) -> Unit,
    onClearCookies: () -> Unit,
    onSetPureBlackAmoled: (Boolean) -> Unit,
    onSetHighContrastBorders: (Boolean) -> Unit,
    onSetGlassBlurRadius: (Float) -> Unit,
    onSetDockOpacity: (Float) -> Unit,
    onSetDockWidthPercent: (Int) -> Unit,
    onSetDefaultLaunchTab: (String) -> Unit,
    onSetGridColumns: (Int) -> Unit,
    onSetShowGridBadges: (Boolean) -> Unit,
    onSetAutoNext: (Boolean) -> Unit,
    onSetStartMuted: (Boolean) -> Unit,
    onSetPinchToZoom: (Boolean) -> Unit,
    onSetHoldRight2x: (Boolean) -> Unit,
    onSetDoubleTapFavorite: (Boolean) -> Unit,
    onSetTapToMute: (Boolean) -> Unit,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onSetAutoLockOnStop: (Boolean) -> Unit,
    onSetAlwaysSecureWindow: (Boolean) -> Unit,
    onClearTemp: () -> Unit,
    onCleanOrphans: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onVerifyNukePrivate: (onVerified: () -> Unit) -> Unit,
    onNukeCategory: (VaultCategory) -> Unit
) {
    val config = LocalGlassConfig.current
    var showPasteCookiesDialog by remember { mutableStateOf(false) }
    var confirmNukeCategory by remember { mutableStateOf<VaultCategory?>(null) }
    var confirmCleanOrphans by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(config.canvasColor)
            .statusBarsPadding()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineLarge,
                    color = VaultColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }

            // 1. EXTRACTOR & COOKIES
            item { SectionLabel("EXTRACTOR & SESSIONS") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ActionRow(
                            icon = Icons.Rounded.SystemUpdateAlt,
                            title = "Update Extractor (yt-dlp Nightly)",
                            subtitle = extractorStatus ?: "Version: ${settings.ytDlpVersion}",
                            loading = isUpdatingExtractor,
                            enabled = !isUpdatingExtractor,
                            onClick = onUpdateExtractor
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.RestartAlt,
                            title = "Reset Binaries & Re-fetch Nightly",
                            subtitle = "Clears stale extracted yt-dlp binary & forces update",
                            enabled = !isUpdatingExtractor,
                            onClick = onResetBinariesAndUpdate
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.Cookie,
                            title = "WebView Login & Cookie Exporter",
                            subtitle = if (hasCookies) "Active cookies.txt saved privately"
                            else "Sign in to Instagram / Reddit / YouTube",
                            trailingLabel = if (hasCookies) "Clear" else null,
                            trailingColor = VaultColors.SubtleDanger,
                            onTrailingClick = onClearCookies,
                            onClick = onOpenCookieLogin
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.SaveAlt,
                            title = "Paste Netscape cookies.txt",
                            subtitle = "Import cookies exported from desktop browser",
                            onClick = { showPasteCookiesDialog = true }
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Saved Cookies",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = VaultColors.TextSecondary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = if (savedCookieDomains.isEmpty()) "None"
                                else savedCookieDomains.joinToString(" · ") { "$it ✓" },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (savedCookieDomains.isEmpty()) VaultColors.TextTertiary else VaultColors.TextPrimary
                            )
                        }
                    }
                }
            }

            // 2. SECURITY
            item { SectionLabel("SECURITY & PRIVACY") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ToggleRow(
                            icon = Icons.Rounded.Fingerprint,
                            title = "Fingerprint / Device Lock",
                            subtitle = "Required after confirmation prompt on locked tab",
                            checked = settings.biometricEnabled,
                            onCheckedChange = onSetBiometricEnabled
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            icon = Icons.Rounded.Security,
                            title = "Auto-Lock on Background",
                            subtitle = "Lock private section immediately on ON_STOP",
                            checked = settings.autoLockOnStop,
                            onCheckedChange = onSetAutoLockOnStop
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            title = "Always Mask Screenshots",
                            subtitle = "Apply FLAG_SECURE on SFW and Add tabs too",
                            checked = settings.alwaysSecureWindow,
                            onCheckedChange = onSetAlwaysSecureWindow
                        )
                    }
                }
            }

            // 3. DISPLAY & LIQUID GLASS
            item { SectionLabel("AMOLED & LIQUID GLASS") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ToggleRow(
                            title = "Pure Pitch-Black AMOLED",
                            subtitle = if (settings.pureBlackAmoled) "#000000 true black" else "#0A0A0C soft graphite",
                            checked = settings.pureBlackAmoled,
                            onCheckedChange = onSetPureBlackAmoled
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            title = "High-Contrast Glass Borders",
                            subtitle = "Crisper hairline rims around translucent surfaces",
                            checked = settings.highContrastBorders,
                            onCheckedChange = onSetHighContrastBorders
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        SliderRow(
                            title = "Glass Blur Radius",
                            valueLabel = "${settings.glassBlurRadius.roundToInt()} px",
                            value = settings.glassBlurRadius,
                            valueRange = 0f..40f,
                            onValueChange = onSetGlassBlurRadius
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        SliderRow(
                            title = "Dock Opacity",
                            valueLabel = "${(settings.dockOpacity * 100).roundToInt()}%",
                            value = settings.dockOpacity,
                            valueRange = 0.45f..0.96f,
                            onValueChange = onSetDockOpacity
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        PresetRow(
                            title = "Dock Width",
                            options = listOf(72 to "72%", 80 to "80%", 90 to "90%"),
                            selected = settings.dockWidthPercent,
                            onSelect = onSetDockWidthPercent
                        )
                    }
                }
            }

            // 4. NAVIGATION & GRID
            item { SectionLabel("NAVIGATION & GRID") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PresetRow(
                            title = "Default Launch Tab",
                            options = listOf("SFW" to "Main Vault", "ADD" to "Add (+)"),
                            selected = settings.defaultLaunchTab,
                            onSelect = onSetDefaultLaunchTab
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        PresetRow(
                            title = "Grid Columns",
                            options = listOf(2 to "2", 3 to "3", 4 to "4"),
                            selected = settings.gridColumns,
                            onSelect = onSetGridColumns
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            title = "Show Media Badges",
                            subtitle = "Display ▶ duration, IMG, and carousel slide count",
                            checked = settings.showGridBadges,
                            onCheckedChange = onSetShowGridBadges
                        )
                    }
                }
            }

            // 5. PLAYBACK & GESTURES
            item { SectionLabel("PLAYBACK & GESTURES") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ToggleRow(
                            icon = Icons.Rounded.Tune,
                            title = "Auto-Scroll",
                            subtitle = if (settings.autoNext) "Advances to next video when finished" else "Loops current video",
                            checked = settings.autoNext,
                            onCheckedChange = onSetAutoNext
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            title = "Start Muted",
                            subtitle = "Mute audio when opening the video viewer",
                            checked = settings.startMuted,
                            onCheckedChange = onSetStartMuted
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ToggleRow(
                            title = "Pinch-to-Zoom",
                            subtitle = "Zoom videos & photos manually beyond Fit",
                            checked = settings.pinchToZoomEnabled,
                            onCheckedChange = onSetPinchToZoom
                        )
                    }
                }
            }

            // 6. STORAGE & EXPORT
            item { SectionLabel("STORAGE & EXPORT") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Total Vault Storage",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = storageUsage?.let { FormatUtils.formatBytes(it.totalBytes) } ?: "—",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextPrimary
                            )
                        }
                        if (storageUsage != null) {
                            StorageStatRow(
                                label = "Vault (${storageUsage.sfwVideoCount} videos, ${storageUsage.sfwPhotoCount} photos)",
                                value = FormatUtils.formatBytes(storageUsage.sfwBytes)
                            )
                            StorageStatRow(
                                label = "Private (${storageUsage.nsfwVideoCount} videos, ${storageUsage.nsfwPhotoCount} photos)",
                                value = FormatUtils.formatBytes(storageUsage.nsfwBytes)
                            )
                            StorageStatRow(
                                label = "Music (${storageUsage.musicTrackCount} tracks)",
                                value = FormatUtils.formatBytes(storageUsage.musicBytes)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Temp cache: ${FormatUtils.formatBytes(storageUsage.tempBytes)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VaultColors.TextSecondary
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(onClick = onClearTemp)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Clean",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = VaultColors.TextPrimary
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = config.defaultBorderColor)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { confirmCleanOrphans = true }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = null,
                                    tint = VaultColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Clean up orphaned files",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = VaultColors.TextPrimary
                                    )
                                    Text(
                                        text = "Delete unreferenced files & missing DB rows",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VaultColors.TextSecondary
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = config.defaultBorderColor)
                        Text(
                            text = "Original untouched exports save to Movies/ReelVault & Pictures/ReelVault.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextTertiary
                        )
                    }
                }
            }
            // 6b. LOCAL BACKUP & RESTORE (SAF JSON — no cookies exported)
            item { SectionLabel("BACKUP & RESTORE") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ActionRow(
                            icon = Icons.Rounded.Upload,
                            title = "Export Backup (JSON)",
                            subtitle = "Save links, titles, tags, favorites & playlists (no cookies)",
                            onClick = onExportBackup
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.Download,
                            title = "Import Backup (JSON)",
                            subtitle = "Merge playlists, tags & optionally queue missing links",
                            onClick = onImportBackup
                        )
                    }
                }
            }
            // 7. CATEGORY WIPE CONTROLS (NO "Nuke All" button)
            item { SectionLabel("DATA MANAGEMENT") }
            item {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillSubtle,
                    blurRadiusPx = 0f
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ActionRow(
                            icon = Icons.Rounded.DeleteForever,
                            title = "Nuke Public",
                            subtitle = "Delete all public videos, photos & carousels",
                            tint = VaultColors.SubtleDanger,
                            onClick = { confirmNukeCategory = VaultCategory.SFW }
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.Fingerprint,
                            title = "Nuke Private",
                            subtitle = "Requires unlock • Delete all private items",
                            tint = VaultColors.SubtleDanger,
                            onClick = {
                                onVerifyNukePrivate {
                                    confirmNukeCategory = VaultCategory.NSFW
                                }
                            }
                        )
                        HorizontalDivider(color = config.defaultBorderColor)
                        ActionRow(
                            icon = Icons.Rounded.DeleteForever,
                            title = "Nuke Music",
                            subtitle = "Delete all saved music tracks",
                            tint = VaultColors.SubtleDanger,
                            onClick = { confirmNukeCategory = VaultCategory.MUSIC }
                        )
                    }
                }
            }
        }
    }

    if (showPasteCookiesDialog) {
        PasteCookiesDialog(
            onDismiss = { showPasteCookiesDialog = false },
            onSave = { content ->
                onImportRawCookies(content)
                showPasteCookiesDialog = false
            }
        )
    }

    confirmNukeCategory?.let { target ->
        val (title, message) = when (target) {
            VaultCategory.SFW -> "Nuke Public vault?" to
                "Permanently deletes all public items and files. Private, Music, and saved cookies stay intact."
            VaultCategory.NSFW -> "Nuke Private vault?" to
                "Permanently deletes all private items and files. Public, Music, and saved cookies stay intact."
            VaultCategory.MUSIC -> "Nuke Music vault?" to
                "Permanently deletes all music items and files. Public, Private, and saved cookies stay intact."
        }
        GlassConfirmDialog(
            title = title,
            message = message,
            confirmLabel = "Delete All",
            isDestructive = true,
            onCancel = { confirmNukeCategory = null },
            onConfirm = {
                confirmNukeCategory = null
                onNukeCategory(target)
            }
        )
    }

    if (confirmCleanOrphans) {
        GlassConfirmDialog(
            title = "Clean up orphaned files?",
            message = "Deletes unreferenced media/thumbnail files in app-private storage and removes database rows whose local files are missing.",
            confirmLabel = "Clean Up",
            onCancel = { confirmCleanOrphans = false },
            onConfirm = {
                confirmCleanOrphans = false
                onCleanOrphans()
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(
            fontSize = 11.sp,
            letterSpacing = 0.8.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = VaultColors.TextTertiary,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    loading: Boolean = false,
    enabled: Boolean = true,
    tint: Color = VaultColors.TextPrimary,
    trailingLabel: String? = null,
    trailingColor: Color = VaultColors.TextPrimary,
    onTrailingClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = VaultColors.TextPrimary
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = tint
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.TextSecondary
            )
        }
        if (trailingLabel != null && onTrailingClick != null) {
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelMedium,
                color = trailingColor,
                modifier = Modifier
                    .clickable(onClick = onTrailingClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = VaultColors.TextPrimary,
                modifier = Modifier.size(21.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = VaultColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.TextSecondary
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = VaultColors.PitchBlack,
                checkedTrackColor = VaultColors.TextPrimary,
                uncheckedThumbColor = VaultColors.TextSecondary,
                uncheckedTrackColor = Color(0xFF2C2C2E),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = VaultColors.TextSecondary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = VaultColors.TextPrimary,
                activeTrackColor = VaultColors.TextPrimary,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
    }
}

@Composable
private fun <T> PresetRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val config = LocalGlassConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                        .border(
                            width = 1.dp,
                            color = if (isSelected) config.specularBorderColor else config.defaultBorderColor,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelect(value) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) VaultColors.TextPrimary else VaultColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextSecondary
        )
    }
}

@Composable
private fun PasteCookiesDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = VaultColors.GlassBorderSpecular,
                blurRadiusPx = 0f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Paste Netscape cookies.txt",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(Color(0xFF0A0A0C), RoundedCornerShape(14.dp))
                            .border(1.dp, VaultColors.GlassBorder, RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "# Netscape HTTP Cookie File\n.instagram.com\tTRUE\t/\tTRUE\t...",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = VaultColors.TextTertiary
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                color = VaultColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(VaultColors.TextPrimary),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clickable(onClick = onDismiss),
                            shape = RoundedCornerShape(14.dp),
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Text("Cancel", style = MaterialTheme.typography.bodyMedium, color = VaultColors.TextSecondary)
                        }
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clickable(enabled = text.isNotBlank()) { onSave(text) },
                            shape = RoundedCornerShape(14.dp),
                            fillColor = Color(0xE6FFFFFF),
                            borderColor = Color.Transparent,
                            specularAlpha = 0f
                        ) {
                            Text(
                                "Save Cookies",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = VaultColors.PitchBlack
                            )
                        }
                    }
                }
            }
        }
    }
}
