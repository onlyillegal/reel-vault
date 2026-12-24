package com.onlyillegal.reelvault.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onlyillegal.reelvault.data.prefs.VaultSettings
import com.onlyillegal.reelvault.data.storage.StorageUsage
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.theme.VaultColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: VaultSettings,
    storageUsage: StorageUsage?,
    hasCookies: Boolean,
    isUpdatingExtractor: Boolean,
    extractorStatus: String?,
    onDismiss: () -> Unit,
    onUpdateExtractor: () -> Unit,
    onOpenCookieLogin: () -> Unit,
    onClearCookies: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleAutoNext: (Boolean) -> Unit,
    onToggleStartMuted: (Boolean) -> Unit,
    onClearTemp: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VaultColors.ElevatedSheet,
        contentColor = VaultColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = VaultColors.TextPrimary
            )

            // Extractor Update Card
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isUpdatingExtractor, onClick = onUpdateExtractor),
                shape = RoundedCornerShape(18.dp),
                fillColor = VaultColors.GlassFillSubtle,
                blurRadiusPx = 0f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isUpdatingExtractor) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = VaultColors.TextPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Update Extractor (yt-dlp)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = extractorStatus ?: "Version: ${settings.ytDlpVersion} (nightly)",
                            style = MaterialTheme.typography.labelMedium,
                            color = VaultColors.TextSecondary
                        )
                    }
                }
            }

            // Cookies / Session Login Card
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenCookieLogin),
                shape = RoundedCornerShape(18.dp),
                fillColor = VaultColors.GlassFillSubtle,
                blurRadiusPx = 0f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cookie,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Import Cookies / Session Login",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (hasCookies) "Active cookies saved locally"
                            else "Sign in for age-gated or private links",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextSecondary
                        )
                    }
                    if (hasCookies) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = VaultColors.SubtleDanger,
                            modifier = Modifier
                                .clickable(onClick = onClearCookies)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Security & Playback Toggles
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                fillColor = VaultColors.GlassFillSubtle,
                blurRadiusPx = 0f
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingToggleRow(
                        title = "Biometric / PIN Lock",
                        subtitle = "Require verification before opening private clips",
                        checked = settings.biometricEnabled,
                        onCheckedChange = onToggleBiometric,
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    )
                    HorizontalDivider(color = VaultColors.GlassBorder)
                    SettingToggleRow(
                        title = "Auto-Next Playback",
                        subtitle = if (settings.autoNext) "Advance when clip ends" else "Loop current clip",
                        checked = settings.autoNext,
                        onCheckedChange = onToggleAutoNext
                    )
                    HorizontalDivider(color = VaultColors.GlassBorder)
                    SettingToggleRow(
                        title = "Start Muted",
                        subtitle = "Mute audio when entering feeds",
                        checked = settings.startMuted,
                        onCheckedChange = onToggleStartMuted
                    )
                }
            }

            // Storage Usage Breakdown
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                fillColor = VaultColors.GlassFillSubtle,
                blurRadiusPx = 0f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Storage Usage",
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
                        StorageStatLine("Vault", storageUsage.sfwCount, storageUsage.sfwBytes)
                        StorageStatLine("Private", storageUsage.nsfwCount, storageUsage.nsfwBytes)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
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
                                    .clickable(onClick = onClearTemp)
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = VaultColors.TextSecondary,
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
                }
            }
        }
    }
}

@Composable
private fun StorageStatLine(label: String, count: Int, bytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$label ($count)",
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextSecondary
        )
        Text(
            text = FormatUtils.formatBytes(bytes),
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextSecondary
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leading: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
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
