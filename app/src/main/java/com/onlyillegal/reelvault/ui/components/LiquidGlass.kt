package com.onlyillegal.reelvault.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onlyillegal.reelvault.ui.theme.VaultColors

/**
 * Apple Liquid Glass surface: renders a subtle RenderEffect-blurred translucent backdrop layer
 * on Android 12+ underneath crisp foreground content (so text/icons remain razor-sharp),
 * topped with a delicate top-down specular sheen and crisp 1.dp hairline border.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    fillColor: Color = VaultColors.GlassFill,
    borderColor: Color = VaultColors.GlassBorder,
    borderWidth: Dp = 1.dp,
    blurRadiusPx: Float = 24f,
    specularAlpha: Float = 0.08f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val specularBrush = remember(specularAlpha) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = specularAlpha),
                Color.White.copy(alpha = specularAlpha * 0.15f),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(width = borderWidth, color = borderColor, shape = shape),
        contentAlignment = contentAlignment
    ) {
        // Blurred frosted glass substrate (kept behind content so foreground never blurs)
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadiusPx > 0f) {
                        renderEffect = RenderEffect.createBlurEffect(
                            blurRadiusPx,
                            blurRadiusPx,
                            Shader.TileMode.CLAMP
                        ).asComposeRenderEffect()
                    }
                }
                .background(fillColor)
        )
        // Subtle specular sheen layer
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(specularBrush)
        )
        // Crisp foreground content
        content()
    }
}

@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    fillColor: Color = VaultColors.GlassFill,
    borderColor: Color = VaultColors.GlassBorder,
    haptic: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glassButtonScale"
    )
    val haptics = LocalHapticFeedback.current

    LiquidGlassSurface(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        shape = CircleShape,
        fillColor = fillColor,
        borderColor = borderColor,
        content = content
    )
}
