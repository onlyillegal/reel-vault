package com.onlyillegal.reelvault.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.onlyillegal.reelvault.ui.theme.VaultColors

enum class VaultTab {
    SFW,
    MUSIC,
    ADD,
    NSFW,
    SETTINGS
}

/**
 * Wide floating Liquid Glass pill dock with 5 equal-sized vector icons and zero text labels:
 * 1. Main Vault (SFW)
 * 2. Music
 * 3. Add (+)
 * 4. Private (NSFW Lock)
 * 5. Settings (Gear)
 */
@Composable
fun LiquidGlassDock(
    activeTab: VaultTab,
    onSelectTab: (VaultTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalGlassConfig.current
    val widthFraction = (config.dockWidthPercent / 100f).coerceIn(0.76f, 0.94f)
    val dockFill = Color(0xFF141416).copy(alpha = config.dockOpacity.coerceIn(0.45f, 0.96f))

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth(widthFraction)
                .height(58.dp),
            shape = RoundedCornerShape(30.dp),
            fillColor = dockFill,
            borderColor = config.defaultBorderColor,
            borderWidth = 1.dp,
            blurRadiusPx = config.blurRadiusPx,
            specularAlpha = 0.10f
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = 5.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DockIconSlot(
                    icon = Icons.Rounded.SmartDisplay,
                    contentDescription = "Main Vault",
                    selected = activeTab == VaultTab.SFW,
                    onClick = { onSelectTab(VaultTab.SFW) },
                    modifier = Modifier.weight(1f)
                )
                DockIconSlot(
                    icon = Icons.Rounded.MusicNote,
                    contentDescription = "Music",
                    selected = activeTab == VaultTab.MUSIC,
                    onClick = { onSelectTab(VaultTab.MUSIC) },
                    modifier = Modifier.weight(1f)
                )
                DockIconSlot(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Add",
                    selected = activeTab == VaultTab.ADD,
                    onClick = { onSelectTab(VaultTab.ADD) },
                    modifier = Modifier.weight(1f)
                )
                DockIconSlot(
                    icon = Icons.Rounded.Lock,
                    contentDescription = "Private",
                    selected = activeTab == VaultTab.NSFW,
                    onClick = { onSelectTab(VaultTab.NSFW) },
                    modifier = Modifier.weight(1f)
                )
                DockIconSlot(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    selected = activeTab == VaultTab.SETTINGS,
                    onClick = { onSelectTab(VaultTab.SETTINGS) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DockIconSlot(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val config = LocalGlassConfig.current

    val iconTint by animateColorAsState(
        targetValue = if (selected) VaultColors.TextPrimary else VaultColors.TextSecondary,
        label = "dockTint"
    )
    val pillFill by animateColorAsState(
        targetValue = if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent,
        label = "dockPill"
    )
    val pillBorder by animateColorAsState(
        targetValue = if (selected) config.specularBorderColor else Color.Transparent,
        label = "dockPillBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.0f else 0.94f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dockScale"
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(pillFill)
            .border(width = 1.dp, color = pillBorder, shape = RoundedCornerShape(24.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
    }
}
