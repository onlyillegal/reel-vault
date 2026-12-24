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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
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

@Immutable
data class GlassConfig(
    val canvasColor: Color = VaultColors.PitchBlack,
    val blurRadiusPx: Float = 24f,
    val dockOpacity: Float = 0.85f,
    val dockWidthPercent: Int = 80,
    val highContrastBorders: Boolean = false
) {
    val defaultBorderColor: Color
        get() = if (highContrastBorders) Color.White.copy(alpha = 0.24f) else VaultColors.GlassBorder

    val specularBorderColor: Color
        get() = if (highContrastBorders) Color.White.copy(alpha = 0.36f) else VaultColors.GlassBorderSpecular
}

val LocalGlassConfig = compositionLocalOf { GlassConfig() }

/**
 * Apple Liquid Glass surface: renders a RenderEffect-blurred translucent backdrop layer
 * on Android 12+ underneath crisp foreground content (so text/icons stay razor-sharp),
 * topped with a delicate top-down specular sheen and crisp 1.dp hairline border.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    fillColor: Color = VaultColors.GlassFill,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    blurRadiusPx: Float? = null,
    specularAlpha: Float = 0.08f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val config = LocalGlassConfig.current
    val resolvedBorder = borderColor ?: config.defaultBorderColor
    val resolvedBlur = blurRadiusPx ?: config.blurRadiusPx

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
            .border(width = borderWidth, color = resolvedBorder, shape = shape),
        contentAlignment = contentAlignment
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && resolvedBlur > 0f) {
                        renderEffect = RenderEffect.createBlurEffect(
                            resolvedBlur,
                            resolvedBlur,
                            Shader.TileMode.CLAMP
                        ).asComposeRenderEffect()
                    }
                }
                .background(fillColor)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(specularBrush)
        )
        content()
    }
}

@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    fillColor: Color = VaultColors.GlassFill,
    borderColor: Color? = null,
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
