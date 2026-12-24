package com.onlyillegal.reelvault.ui.screens

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.player.PooledReelPlayer
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Uncropped Reels-style vertical swipe video viewer.
 * Strictly uses AspectRatioFrameLayout.RESIZE_MODE_FIT and ContentScale.Fit thumbnails
 * so every video displays in its exact native aspect ratio centered on pure #000000 AMOLED canvas.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultFeedScreen(
    category: VaultCategory,
    reels: List<ReelEntity>,
    pagerState: PagerState,
    player: PooledReelPlayer,
    isMuted: Boolean,
    autoNext: Boolean,
    isFullscreen: Boolean,
    pinchToZoomEnabled: Boolean,
    holdRight2xEnabled: Boolean,
    doubleTapFavoriteEnabled: Boolean,
    tapToMuteEnabled: Boolean,
    isActiveScreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAutoNext: () -> Unit,
    onBackToGrid: () -> Unit,
    onToggleFavorite: (ReelEntity) -> Unit,
    onSaveToGallery: (ReelEntity) -> Unit,
    onMoveCategory: (ReelEntity) -> Unit,
    onSaveFramePng: (ReelEntity, Long) -> Unit,
    onExtractAudioM4a: (ReelEntity) -> Unit,
    onExportAndRemove: (ReelEntity) -> Unit,
    onDelete: (ReelEntity) -> Unit,
    onMarkWatched: (ReelEntity) -> Unit,
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val firstFrameRendered by player.firstFrameRendered.collectAsState()
    val endedSignal by player.endedSignal.collectAsState()

    var showSpeed2x by remember { mutableStateOf(false) }
    var showMuteIndicator by remember { mutableStateOf(false) }
    var showFavoriteBurst by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomOffset by remember { mutableStateOf(Offset.Zero) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    var menuReel by remember { mutableStateOf<ReelEntity?>(null) }
    var deleteConfirmReel by remember { mutableStateOf<ReelEntity?>(null) }
    var exportConfirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(exportConfirmAction) {
        onNsfwExportConfirmChange(exportConfirmAction != null)
    }

    // Reset zoom smoothly whenever user swipes to another video
    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        zoomOffset = Offset.Zero
    }

    LaunchedEffect(endedSignal) {
        if (endedSignal > 0L && autoNext && isActiveScreen && reels.isNotEmpty()) {
            val next = pagerState.currentPage + 1
            if (next < reels.size) {
                pagerState.animateScrollToPage(next)
            }
        }
    }

    val currentReel = reels.getOrNull(pagerState.currentPage)
    LaunchedEffect(currentReel?.id, currentReel?.localVideoPath, isActiveScreen, isMuted, autoNext) {
        if (isActiveScreen && currentReel != null) {
            player.playLocalFile(
                path = currentReel.localVideoPath,
                loop = !autoNext,
                muted = isMuted
            )
            onMarkWatched(currentReel)
        } else {
            player.pause()
        }
    }

    LaunchedEffect(currentReel?.id, isActiveScreen) {
        while (isActiveScreen && currentReel != null) {
            if (!isScrubbing) {
                positionMs = player.exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = player.exoPlayer.duration
                durationMs = if (d > 0L) d else currentReel.durationMs
            }
            delay(100L)
        }
    }

    LaunchedEffect(showMuteIndicator) {
        if (showMuteIndicator) {
            delay(850L)
            showMuteIndicator = false
        }
    }

    LaunchedEffect(showFavoriteBurst) {
        if (showFavoriteBurst) {
            delay(650L)
            showFavoriteBurst = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            player.setSpeed(1.0f)
        }
    }

    if (reels.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VaultColors.PitchBlack),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (category == VaultCategory.NSFW) Icons.Rounded.Lock
                    else Icons.Rounded.SmartDisplay,
                    contentDescription = null,
                    tint = VaultColors.TextTertiary,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (category == VaultCategory.NSFW) "No private videos" else "No videos yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextSecondary
                )
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.PitchBlack)
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = zoomScale <= 1.02f,
            modifier = Modifier.fillMaxSize(),
            key = { index -> reels.getOrNull(index)?.id ?: "reel_$index" }
        ) { page ->
            val reel = reels.getOrNull(page) ?: return@VerticalPager
            val isCurrent = page == pagerState.currentPage

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(VaultColors.PitchBlack),
                contentAlignment = Alignment.Center
            ) {
                // Single pooled PlayerView strictly fitted to native uncropped aspect ratio
                if (isCurrent) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                this.player = player.exoPlayer
                            }
                        },
                        update = { view ->
                            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            if (view.player !== player.exoPlayer) {
                                view.player = player.exoPlayer
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = zoomOffset.x
                                translationY = zoomOffset.y
                            }
                    )
                }

                // Cached thumbnail shown seamlessly in exact original aspect ratio until first frame renders
                val showThumb = !isCurrent || !firstFrameRendered
                if (showThumb && reel.thumbPath.isNotEmpty() && File(reel.thumbPath).exists()) {
                    AsyncImage(
                        model = File(reel.thumbPath),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (isCurrent) {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = zoomOffset.x
                                    translationY = zoomOffset.y
                                }
                            }
                    )
                }

                // Subtle bottom scrim only when overlays are visible
                if (!isFullscreen) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(210.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                )
                            )
                    )
                }

                // Gesture layer: optional pinch-to-zoom, single-tap mute/restore, double-tap favorite/reset zoom
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(reel.id, tapToMuteEnabled, doubleTapFavoriteEnabled, isFullscreen, pinchToZoomEnabled) {
                            detectTapGestures(
                                onTap = {
                                    if (isFullscreen) {
                                        onToggleFullscreen()
                                    } else if (tapToMuteEnabled) {
                                        onToggleMute()
                                        showMuteIndicator = true
                                    }
                                },
                                onDoubleTap = {
                                    if (zoomScale > 1.05f) {
                                        zoomScale = 1f
                                        zoomOffset = Offset.Zero
                                    } else if (doubleTapFavoriteEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (!reel.isFavorite) {
                                            onToggleFavorite(reel)
                                        }
                                        showFavoriteBurst = true
                                    }
                                }
                            )
                        }
                        .then(
                            if (pinchToZoomEnabled) {
                                Modifier.pointerInput(reel.id) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        do {
                                            val event = awaitPointerEvent()
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            val pointerCount = event.changes.count { it.pressed }
                                            if (pointerCount >= 2 || zoomScale > 1.02f) {
                                                val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                                val maxX = (size.width * (newScale - 1f)) / 2f
                                                val maxY = (size.height * (newScale - 1f)) / 2f
                                                zoomScale = newScale
                                                zoomOffset = if (newScale <= 1.01f) {
                                                    Offset.Zero
                                                } else {
                                                    Offset(
                                                        x = (zoomOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                                        y = (zoomOffset.y + panChange.y).coerceIn(-maxY, maxY)
                                                    )
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                            } else Modifier
                        )
                )

                // Right-edge hold zone for 2x playback speed
                if (holdRight2xEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .fillMaxWidth(0.22f)
                            .pointerInput(reel.id) {
                                detectTapGestures(
                                    onPress = {
                                        val pressJob = scope.launch {
                                            delay(220L)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showSpeed2x = true
                                            player.setSpeed(2.0f)
                                        }
                                        tryAwaitRelease()
                                        pressJob.cancel()
                                        if (showSpeed2x) {
                                            showSpeed2x = false
                                            player.setSpeed(1.0f)
                                        }
                                    }
                                )
                            }
                    )
                }

                // Bottom-left caption & metadata (hidden in full-screen mode)
                AnimatedVisibility(
                    visible = !isFullscreen,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 88.dp, bottom = 104.dp)
                ) {
                    Column {
                        Text(
                            text = if (category == VaultCategory.NSFW) "Private clip" else reel.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = VaultColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                append(reel.platform)
                                if (reel.durationMs > 0L) {
                                    append("  •  ")
                                    append(FormatUtils.formatDuration(reel.durationMs))
                                }
                                append("  •  ")
                                append(FormatUtils.formatBytes(reel.fileSizeBytes))
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = VaultColors.TextSecondary
                        )
                    }
                }

                // Right-side minimal Liquid Glass action rail (hidden in full-screen mode)
                AnimatedVisibility(
                    visible = !isFullscreen,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 14.dp, bottom = 104.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LiquidGlassIconButton(
                            onClick = { onToggleFavorite(reel) },
                            size = 46.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = if (reel.isFavorite) Icons.Rounded.Favorite
                                else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (reel.isFavorite) VaultColors.FavoriteHeart else VaultColors.TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        LiquidGlassIconButton(
                            onClick = {
                                if (category == VaultCategory.NSFW) {
                                    exportConfirmAction = { onSaveToGallery(reel) }
                                } else {
                                    onSaveToGallery(reel)
                                }
                            },
                            size = 46.dp,
                            fillColor = VaultColors.GlassFillSubtle,
                            borderColor = if (reel.savedToGallery) {
                                VaultColors.SavedCheck.copy(alpha = 0.55f)
                            } else null
                        ) {
                            Icon(
                                imageVector = if (reel.savedToGallery) Icons.Rounded.Check
                                else Icons.Rounded.Download,
                                contentDescription = "Save to Gallery",
                                tint = if (reel.savedToGallery) VaultColors.SavedCheck else VaultColors.TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        LiquidGlassIconButton(
                            onClick = { onMoveCategory(reel) },
                            size = 46.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = "Move Category",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        LiquidGlassIconButton(
                            onClick = { menuReel = reel },
                            size = 46.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "More",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        // Top Bar: Back to Grid + Loop/Auto-Next + Compact Full-Screen Toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(top = 12.dp, start = 14.dp, end = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = !isFullscreen, enter = fadeIn(), exit = fadeOut()) {
                LiquidGlassIconButton(
                    onClick = onBackToGrid,
                    size = 38.dp,
                    fillColor = VaultColors.GlassFillSubtle
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Back to Grid",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            if (isFullscreen) {
                Spacer(modifier = Modifier.width(1.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(visible = !isFullscreen, enter = fadeIn(), exit = fadeOut()) {
                    LiquidGlassIconButton(
                        onClick = onToggleAutoNext,
                        size = 38.dp,
                        fillColor = VaultColors.GlassFillSubtle
                    ) {
                        Icon(
                            imageVector = if (autoNext) Icons.Rounded.SkipNext else Icons.Rounded.RepeatOne,
                            contentDescription = if (autoNext) "Auto-Next" else "Loop",
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                // Compact top-right Full-Screen toggle icon (always reachable)
                LiquidGlassIconButton(
                    onClick = onToggleFullscreen,
                    size = 38.dp,
                    fillColor = VaultColors.GlassFillSubtle
                ) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit
                        else Icons.Rounded.Fullscreen,
                        contentDescription = if (isFullscreen) "Exit Full Screen" else "Full Screen",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // 2x Speed Pill Indicator
        AnimatedVisibility(
            visible = showSpeed2x,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 14.dp)
        ) {
            LiquidGlassSurface(
                shape = RoundedCornerShape(16.dp),
                fillColor = VaultColors.GlassFillStrong
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "2×",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextPrimary
                    )
                }
            }
        }

        // Mute/Unmute feedback
        AnimatedVisibility(
            visible = showMuteIndicator,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            LiquidGlassSurface(
                shape = CircleShape,
                fillColor = VaultColors.GlassFillStrong,
                modifier = Modifier.size(64.dp)
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = VaultColors.TextPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Double-tap favorite heart burst
        val burstScale by animateFloatAsState(
            targetValue = if (showFavoriteBurst) 1.05f else 0.6f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "heartBurst"
        )
        AnimatedVisibility(
            visible = showFavoriteBurst,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .size(84.dp)
                    .graphicsLayer {
                        scaleX = burstScale
                        scaleY = burstScale
                    }
            )
        }

        // Scrubbable bottom hairline progress bar (hidden in full-screen mode)
        val activeFraction = if (isScrubbing) {
            scrubFraction
        } else if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        AnimatedVisibility(
            visible = !isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 82.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(durationMs) {
                        detectTapGestures { offset ->
                            if (durationMs > 0L) {
                                val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                player.seekTo((f * durationMs).toLong())
                                positionMs = (f * durationMs).toLong()
                            }
                        }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isScrubbing = true
                                scrubFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                if (durationMs > 0L) {
                                    val target = (scrubFraction * durationMs).toLong()
                                    player.seekTo(target)
                                    positionMs = target
                                }
                                isScrubbing = false
                            },
                            onDragCancel = { isScrubbing = false },
                            onHorizontalDrag = { change, _ ->
                                scrubFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isScrubbing) 4.dp else 2.dp)
                        .background(Color.White.copy(alpha = 0.22f), CircleShape)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeFraction)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.92f), CircleShape)
                    )
                }
            }
        }
    }

    menuReel?.let { reel ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { menuReel = null },
            sheetState = sheetState,
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary,
            scrimColor = Color.Black.copy(alpha = 0.6f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FeedSheetActionItem(
                    icon = Icons.Rounded.Image,
                    label = "Save Current Frame (PNG)",
                    onClick = {
                        val pos = player.exoPlayer.currentPosition
                        menuReel = null
                        onSaveFramePng(reel, pos)
                    }
                )
                FeedSheetActionItem(
                    icon = Icons.Rounded.Audiotrack,
                    label = "Extract Audio (.m4a)",
                    onClick = {
                        menuReel = null
                        onExtractAudioM4a(reel)
                    }
                )
                FeedSheetActionItem(
                    icon = Icons.Rounded.Download,
                    label = "Export & Remove from Vault",
                    onClick = {
                        menuReel = null
                        if (category == VaultCategory.NSFW) {
                            exportConfirmAction = { onExportAndRemove(reel) }
                        } else {
                            onExportAndRemove(reel)
                        }
                    }
                )
                FeedSheetActionItem(
                    icon = Icons.Rounded.OpenInBrowser,
                    label = "Open Original URL",
                    onClick = {
                        menuReel = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(reel.sourceUrl)))
                        }
                    }
                )
                FeedSheetActionItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete from Vault",
                    tint = VaultColors.SubtleDanger,
                    onClick = {
                        menuReel = null
                        deleteConfirmReel = reel
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    exportConfirmAction?.let { action ->
        GlassConfirmDialog(
            title = "Export private clip?",
            message = "This copies the exact original file into public Movies/ReelVault.",
            confirmLabel = "Export",
            onCancel = { exportConfirmAction = null },
            onConfirm = {
                exportConfirmAction = null
                action()
            }
        )
    }

    deleteConfirmReel?.let { reel ->
        GlassConfirmDialog(
            title = "Delete clip?",
            message = "This permanently removes the offline copy from your vault.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { deleteConfirmReel = null },
            onConfirm = {
                deleteConfirmReel = null
                onDelete(reel)
            }
        )
    }
}

@Composable
private fun FeedSheetActionItem(
    icon: ImageVector,
    label: String,
    tint: Color = VaultColors.TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}
