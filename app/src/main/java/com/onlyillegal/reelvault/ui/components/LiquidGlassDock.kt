package com.onlyillegal.reelvault.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.onlyillegal.reelvault.ui.theme.VaultColors

enum class VaultTab {
    SFW,
    ADD,
    NSFW
}

/**
 * Floating translucent Liquid Glass pill dock with strictly 3 vector icons and ZERO text labels.
 * - Left: SFW Feed icon (double-tap when active toggles Feed <-> Grid)
 * - Center: Elevated 58.dp circular '+' button (default launch tab)
 * - Right: Discreet Lock icon for NSFW (always gated by confirmation dialog; double-tap toggles Grid)
 */
@Composable
fun LiquidGlassDock(
    activeTab: VaultTab,
    onSfwTap: () -> Unit,
    onSfwDoubleTap: () -> Unit,
    onAddTap: () -> Unit,
    onNsfwTap: () -> Unit,
    onNsfwDoubleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    val sfwTint by animateColorAsState(
        targetValue = if (activeTab == VaultTab.SFW) VaultColors.TextPrimary else VaultColors.TextSecondary,
        label = "sfwTint"
    )
    val nsfwTint by animateColorAsState(
        targetValue = if (activeTab == VaultTab.NSFW) VaultColors.TextPrimary else VaultColors.TextSecondary,
        label = "nsfwTint"
    )
    val addScale by animateFloatAsState(
        targetValue = if (activeTab == VaultTab.ADD) 1.05f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "addScale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Horizontal floating frosted pill dock
        LiquidGlassSurface(
            modifier = Modifier
                .height(54.dp)
                .width(228.dp),
            shape = RoundedCornerShape(30.dp),
            fillColor = VaultColors.GlassFillStrong,
            borderColor = VaultColors.GlassBorder,
            borderWidth = 1.dp,
            specularAlpha = 0.09f
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left Icon: SFW Feed / Grid toggle
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(activeTab) {
                            detectTapGestures(
                                onTap = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSfwTap()
                                },
                                onDoubleTap = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSfwDoubleTap()
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = sfwTint,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Space reserved for the elevated center '+' button
                Spacer(modifier = Modifier.width(62.dp))

                // Right Icon: Discreet Lock icon (NSFW)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(activeTab) {
                            detectTapGestures(
                                onTap = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNsfwTap()
                                },
                                onDoubleTap = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onNsfwDoubleTap()
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = nsfwTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        // Center Icon: Exaggerated elevated 58.dp circular Liquid Glass '+' button
        LiquidGlassSurface(
            modifier = Modifier
                .offset(y = (-10).dp)
                .size(58.dp)
                .graphicsLayer {
                    scaleX = addScale
                    scaleY = addScale
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAddTap()
                        }
                    )
                },
            shape = CircleShape,
            fillColor = if (activeTab == VaultTab.ADD) Color(0xE6202024) else VaultColors.GlassFillStrong,
            borderColor = if (activeTab == VaultTab.ADD) VaultColors.GlassBorderSpecular else VaultColors.GlassBorder,
            borderWidth = 1.dp,
            specularAlpha = if (activeTab == VaultTab.ADD) 0.16f else 0.10f
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = VaultColors.TextPrimary,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}
