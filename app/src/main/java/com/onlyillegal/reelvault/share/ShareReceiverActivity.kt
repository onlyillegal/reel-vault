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

        // Check if launched directly via an Android Direct Share shortcut target
        val shortcutCategory = resolveDirectShareCategory(intent)
        if (shortcutCategory != null) {
            enqueueAndClose(url, shortcutCategory)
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

                            // Three 1-tap Liquid Glass destination icon buttons (Main Vault / Music / Private)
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
                                            enqueueAndClose(url, VaultCategory.SFW)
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
                                            enqueueAndClose(url, VaultCategory.MUSIC)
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
                                            enqueueAndClose(url, VaultCategory.NSFW)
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
                            }
                        }
                    }
                }
            }
        }
    }

    private fun resolveDirectShareCategory(intent: Intent?): VaultCategory? {
        if (intent == null) return null
        val explicit = intent.getStringExtra(DirectShareHelper.EXTRA_TARGET_CATEGORY)
        if (explicit != null) {
            return runCatching { VaultCategory.valueOf(explicit) }.getOrNull()
        }
        val shortcutId = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        return when (shortcutId) {
            DirectShareHelper.SHORTCUT_SFW -> VaultCategory.SFW
            DirectShareHelper.SHORTCUT_NSFW -> VaultCategory.NSFW
            else -> null
        }
    }

    private fun enqueueAndClose(url: String, category: VaultCategory) {
        val app = application as ReelVaultApp
        val appCtx = applicationContext
        val targetCategory = if (UrlUtils.isYouTubePlaylistUrl(url) && UrlUtils.isMusicYouTubeUrl(url) && category == VaultCategory.SFW) {
            VaultCategory.MUSIC
        } else {
            category
        }
        app.downloadScheduler.enqueue(
            rawUrl = url,
            category = targetCategory,
            onMessage = { msg ->
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
            }
        )
        finish()
        overridePendingTransition(0, 0)
    }
}
