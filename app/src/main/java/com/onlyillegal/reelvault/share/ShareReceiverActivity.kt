package com.onlyillegal.reelvault.share

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutManagerCompat
import com.onlyillegal.reelvault.ReelVaultApp
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.theme.ReelVaultTheme
import com.onlyillegal.reelvault.ui.theme.VaultColors

private data class ResolvedShareTarget(
    val category: VaultCategory,
    val exportToGalleryOnly: Boolean
)

class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedRaw = intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val url = UrlUtils.extractFirstUrl(sharedRaw)

        if (url == null) {
            Toast.makeText(this, "No valid link found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Route directly without a second tap when launched via any of the 4 Direct Share shortcuts
        val directTarget = resolveDirectShareTarget(intent)
        if (directTarget != null) {
            enqueueAndClose(
                url = url,
                category = directTarget.category,
                exportToGalleryOnly = directTarget.exportToGalleryOnly
            )
            return
        }

        val platform = UrlUtils.inferPlatform(url)

        setContent {
            ReelVaultTheme {
                val haptics = LocalHapticFeedback.current
                val dismissInteraction = remember { MutableInteractionSource() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f))
                        .clickable(
                            interactionSource = dismissInteraction,
                            indication = null,
                            onClick = { finish() }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .clickable(enabled = false) {},
                        shape = RoundedCornerShape(28.dp),
                        fillColor = VaultColors.GlassFillStrong,
                        borderColor = VaultColors.GlassBorderSpecular,
                        specularAlpha = 0.14f
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = platform,
                                style = MaterialTheme.typography.titleMedium,
                                color = VaultColors.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodySmall,
                                color = VaultColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(18.dp))

                            // Four 1-tap Liquid Glass destination icon buttons (Vault / Music / Private / Gallery)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LiquidGlassSurface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            enqueueAndClose(url, VaultCategory.SFW, exportToGalleryOnly = false)
                                        },
                                    shape = RoundedCornerShape(22.dp),
                                    fillColor = VaultColors.GlassFill,
                                    borderColor = VaultColors.GlassBorderSpecular
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SmartDisplay,
                                        contentDescription = "Save to Vault",
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                LiquidGlassSurface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            enqueueAndClose(url, VaultCategory.MUSIC, exportToGalleryOnly = false)
                                        },
                                    shape = RoundedCornerShape(22.dp),
                                    fillColor = VaultColors.GlassFill,
                                    borderColor = VaultColors.GlassBorderSpecular
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = "Save to Music",
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(25.dp)
                                    )
                                }
                                LiquidGlassSurface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            enqueueAndClose(url, VaultCategory.NSFW, exportToGalleryOnly = false)
                                        },
                                    shape = RoundedCornerShape(22.dp),
                                    fillColor = VaultColors.GlassFill,
                                    borderColor = VaultColors.GlassBorderSpecular
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Save privately",
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                LiquidGlassSurface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            enqueueAndClose(url, VaultCategory.SFW, exportToGalleryOnly = true)
                                        },
                                    shape = RoundedCornerShape(22.dp),
                                    fillColor = VaultColors.GlassFill,
                                    borderColor = VaultColors.GlassBorderSpecular
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Save to Gallery",
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(25.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun resolveDirectShareTarget(intent: Intent?): ResolvedShareTarget? {
        if (intent == null) return null
        val shortcutId = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        when (shortcutId) {
            DirectShareHelper.SHORTCUT_SFW -> return ResolvedShareTarget(VaultCategory.SFW, exportToGalleryOnly = false)
            DirectShareHelper.SHORTCUT_NSFW -> return ResolvedShareTarget(VaultCategory.NSFW, exportToGalleryOnly = false)
            DirectShareHelper.SHORTCUT_MUSIC -> return ResolvedShareTarget(VaultCategory.MUSIC, exportToGalleryOnly = false)
            DirectShareHelper.SHORTCUT_GALLERY -> return ResolvedShareTarget(VaultCategory.SFW, exportToGalleryOnly = true)
        }
        val exportGallery = intent.getBooleanExtra(DirectShareHelper.EXTRA_EXPORT_GALLERY_ONLY, false)
        if (exportGallery) {
            return ResolvedShareTarget(VaultCategory.SFW, exportToGalleryOnly = true)
        }
        val explicit = intent.getStringExtra(DirectShareHelper.EXTRA_TARGET_CATEGORY)
        if (explicit != null) {
            val cat = runCatching { VaultCategory.valueOf(explicit) }.getOrNull() ?: return null
            return ResolvedShareTarget(cat, exportToGalleryOnly = false)
        }
        return null
    }

    private fun enqueueAndClose(
        url: String,
        category: VaultCategory,
        exportToGalleryOnly: Boolean
    ) {
        val app = application as ReelVaultApp
        val appCtx = applicationContext
        val targetCategory = if (!exportToGalleryOnly &&
            UrlUtils.isYouTubePlaylistUrl(url) &&
            UrlUtils.isMusicYouTubeUrl(url) &&
            category == VaultCategory.SFW
        ) {
            VaultCategory.MUSIC
        } else {
            category
        }
        app.downloadScheduler.enqueue(
            rawUrl = url,
            category = targetCategory,
            exportToGalleryOnly = exportToGalleryOnly,
            onMessage = { msg ->
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
            }
        )
        finish()
        overridePendingTransition(0, 0)
    }
}
