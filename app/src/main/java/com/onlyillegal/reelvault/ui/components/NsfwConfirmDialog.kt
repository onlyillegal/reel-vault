package com.onlyillegal.reelvault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onlyillegal.reelvault.ui.theme.VaultColors

@Composable
fun NsfwConfirmDialog(
    biometricRequired: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClick = onCancel),
            contentAlignment = Alignment.Center
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .padding(horizontal = 32.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(26.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = VaultColors.GlassBorderSpecular,
                borderWidth = 1.dp,
                specularAlpha = 0.12f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = if (biometricRequired) Icons.Rounded.Fingerprint else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Are you sure you want to open this?",
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (biometricRequired) {
                            "Verification required before revealing private clips."
                        } else {
                            "Screenshots and recents previews are masked."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clickable(onClick = onCancel),
                            shape = RoundedCornerShape(14.dp),
                            fillColor = VaultColors.GlassFillSubtle,
                            borderColor = VaultColors.GlassBorder
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = VaultColors.TextSecondary
                            )
                        }
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clickable(onClick = onConfirm),
                            shape = RoundedCornerShape(14.dp),
                            fillColor = Color(0xE6FFFFFF),
                            borderColor = Color.Transparent,
                            specularAlpha = 0f
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                if (biometricRequired) {
                                    Icon(
                                        imageVector = Icons.Rounded.Fingerprint,
                                        contentDescription = null,
                                        tint = VaultColors.PitchBlack,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(
                                    text = "Open",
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
}

@Composable
fun GlassConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDestructive: Boolean = false,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(onClick = onCancel),
            contentAlignment = Alignment.Center
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .padding(horizontal = 32.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = VaultColors.GlassBorderSpecular
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clickable(onClick = onCancel),
                            shape = RoundedCornerShape(14.dp),
                            fillColor = VaultColors.GlassFillSubtle,
                            borderColor = VaultColors.GlassBorder
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.bodyMedium,
                                color = VaultColors.TextSecondary
                            )
                        }
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clickable(onClick = onConfirm),
                            shape = RoundedCornerShape(14.dp),
                            fillColor = if (isDestructive) VaultColors.SubtleDanger.copy(alpha = 0.22f)
                            else Color(0xE6FFFFFF),
                            borderColor = if (isDestructive) VaultColors.SubtleDanger.copy(alpha = 0.55f)
                            else Color.Transparent,
                            specularAlpha = 0f
                        ) {
                            Text(
                                text = confirmLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDestructive) VaultColors.SubtleDanger else VaultColors.PitchBlack
                            )
                        }
                    }
                }
            }
        }
    }
}
