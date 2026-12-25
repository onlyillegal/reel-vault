package com.onlyillegal.reelvault.ui.screens

import android.media.MediaMetadataRetriever
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.player.PooledReelPlayer
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun circularVirtualPageCount(size: Int): Int =
    if (size > 1) Int.MAX_VALUE else size.coerceAtLeast(1)

fun circularRealIndex(virtualPage: Int, size: Int): Int =
    if (size <= 0) 0 else Math.floorMod(virtualPage, size)

fun circularStartPage(realIndex: Int, size: Int): Int {
    if (size <= 1) return 0
    val safeIndex = Math.floorMod(realIndex, size)
    val center = Int.MAX_VALUE / 2
    return center - Math.floorMod(center, size) + safeIndex
}

/**
 * Ultra-minimal zero-overlay vertical video player:
 * - Uncropped AspectRatioFrameLayout.RESIZE_MODE_FIT centered on pure #000000 AMOLED canvas
 * - Zero titles, captions, platform badges, timers, heart/like button, or center pause icon
 * - Single tap anywhere toggles Play/Pause directly with no center overlay
 * - Bottom-right cluster: auto-hiding small Play icon (only while paused) + 3 glass buttons:
 *   1. Mute / Unmute   2. Full-Screen Toggle   3. Three-Dot Menu (...)
 * - Thin draggable bottom seekbar with zero timestamps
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
    pinchToZoomEnabled: Boolean,
    isActiveScreen: Boolean,
    onToggleMute: () -> Unit,
    onToggleAutoNext: () -> Unit,
    onSaveToGallery: (ReelEntity) -> Unit,
    onMoveCategory: (ReelEntity) -> Unit,
    onDelete: (ReelEntity) -> Unit,
    onMarkWatched: (ReelEntity) -> Unit,
    onCopyLink: (String) -> Unit,
    onLoadMore: () -> Unit = {},
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val config = LocalGlassConfig.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val firstFrameRendered by player.firstFrameRendered.collectAsState()
    val endedSignal by player.endedSignal.collectAsState()
    val isExoPlaying by player.isPlaying.collectAsState()

    var isPaused by remember { mutableStateOf(false) }
    var isSpeed2x by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomOffset by remember { mutableStateOf(Offset.Zero) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var retrieverDurationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    var menuReel by remember { mutableStateOf<ReelEntity?>(null) }
    var infoReel by remember { mutableStateOf<ReelEntity?>(null) }
    var deleteConfirmReel by remember { mutableStateOf<ReelEntity?>(null) }
    var exportConfirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(exportConfirmAction) {
        onNsfwExportConfirmChange(exportConfirmAction != null)
    }

    val currentRealIndex = circularRealIndex(pagerState.currentPage, reels.size)

    // End-proximity prefetching: automatically load next page when within 3 items of the end
    LaunchedEffect(currentRealIndex, reels.size) {
        if (reels.isNotEmpty() && currentRealIndex >= reels.size - 3) {
            onLoadMore()
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        zoomOffset = Offset.Zero
        isPaused = false
        if (isSpeed2x) {
            isSpeed2x = false
            player.setSpeed(1.0f)
        }
    }

    val currentItem = reels.getOrNull(currentRealIndex)
    val isCurrentVideo = currentItem?.mediaType == MediaType.VIDEO
    val currentSlideCount = remember(currentItem?.id, currentItem?.carouselPaths, currentItem?.localVideoPath) {
        currentItem?.allMediaPaths()?.size ?: 0
    }
    val isCurrentSinglePhoto = currentItem?.mediaType == MediaType.PHOTO && currentSlideCount <= 1

    val shouldKeepAwake = isActiveScreen && isExoPlaying && !isPaused
    DisposableEffect(view, shouldKeepAwake) {
        view.keepScreenOn = shouldKeepAwake
        onDispose { view.keepScreenOn = false }
    }

    // Fallback duration via MediaMetadataRetriever if item metadata is missing
    LaunchedEffect(currentItem?.id, currentItem?.localVideoPath, isCurrentVideo) {
        retrieverDurationMs = 0L
        val item = currentItem
        if (isCurrentVideo && item != null && item.durationMs <= 0L) {
            val probed = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(item.localVideoPath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } catch (_: Throwable) {
                    0L
                } finally {
                    runCatching { retriever.release() }
                }
            }
            retrieverDurationMs = probed
        }
    }

    // Auto-scroll advances infinitely when toggled ON; otherwise videos loop by default
    val videoEndedBaseline = remember(currentItem?.id, pagerState.currentPage, isActiveScreen, autoNext) {
        endedSignal
    }
    LaunchedEffect(endedSignal, isCurrentVideo, autoNext, isActiveScreen, reels.size) {
        if (isCurrentVideo && endedSignal > videoEndedBaseline && autoNext && isActiveScreen && reels.size > 1) {
            pagerState.animateScrollToPage(pagerState.currentPage + 1)
        }
    }

    // Auto-scroll single photo items after 3000ms; cancel/restart on swipe or leaving screen
    LaunchedEffect(
        pagerState.currentPage,
        pagerState.isScrollInProgress,
        currentItem?.id,
        isCurrentSinglePhoto,
        autoNext,
        isActiveScreen,
        reels.size
    ) {
        if (isCurrentSinglePhoto && autoNext && isActiveScreen && reels.size > 1 && !pagerState.isScrollInProgress) {
            delay(3000L)
            pagerState.animateScrollToPage(pagerState.currentPage + 1)
        }
    }

    LaunchedEffect(currentItem?.id, currentItem?.localVideoPath, isActiveScreen, isMuted, autoNext) {
        if (isActiveScreen && currentItem != null && currentItem.mediaType == MediaType.VIDEO) {
            isPaused = false
            player.playLocalFile(
                path = currentItem.localVideoPath,
                loop = !autoNext,
                muted = isMuted
            )
            onMarkWatched(currentItem)
        } else if (currentItem?.mediaType != MediaType.PHOTO) {
            player.pause()
        }
    }

    LaunchedEffect(currentItem?.id, isActiveScreen, isCurrentVideo, retrieverDurationMs) {
        while (isActiveScreen && currentItem != null && isCurrentVideo) {
            if (!isScrubbing) {
                positionMs = player.exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = player.exoPlayer.duration
                durationMs = when {
                    d != C.TIME_UNSET && d > 0L -> d
                    currentItem.durationMs > 0L -> currentItem.durationMs
                    retrieverDurationMs > 0L -> retrieverDurationMs
                    else -> 0L
                }
            }
            delay(100L)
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
            Icon(
                imageVector = if (category == VaultCategory.NSFW) Icons.Rounded.Lock
                else Icons.Rounded.SmartDisplay,
                contentDescription = null,
                tint = VaultColors.TextTertiary,
                modifier = Modifier.size(38.dp)
            )
        }
        return
    }

    val videoSlideExts = remember { setOf("mp4", "mkv", "webm", "mov", "m4v") }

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
            key = { page ->
                val realIndex = circularRealIndex(page, reels.size)
                val id = reels.getOrNull(realIndex)?.id ?: "reel_$realIndex"
                "${id}_$page"
            }
        ) { page ->
            val realIndex = circularRealIndex(page, reels.size)
            val item = reels.getOrNull(realIndex) ?: return@VerticalPager
            val isCurrent = page == pagerState.currentPage

            if (item.mediaType == MediaType.PHOTO) {
                // Static photo or multi-slide (photo/video) carousel inside the unified vertical feed
                val slidePaths = remember(item.id, item.carouselPaths, item.localVideoPath) {
                    item.allMediaPaths()
                }
                if (slidePaths.size > 1) {
                    val carouselState = rememberPagerState(pageCount = { slidePaths.size })
                    val activeSlidePath = slidePaths.getOrNull(carouselState.currentPage)
                    val activeSlideIsVideo = activeSlidePath != null &&
                        File(activeSlidePath).extension.lowercase() in videoSlideExts
                    LaunchedEffect(isCurrent, isActiveScreen, activeSlidePath, activeSlideIsVideo, isMuted, autoNext) {
                        if (isCurrent && isActiveScreen && activeSlideIsVideo && activeSlidePath != null) {
                            player.playLocalFile(path = activeSlidePath, loop = !autoNext, muted = isMuted)
                        } else if (isCurrent && (!activeSlideIsVideo || !isActiveScreen)) {
                            player.pause()
                        }
                    }

                    // Carousel photo slide: wait 3000ms then advance to next slide (or next vertical item after last slide)
                    LaunchedEffect(
                        isCurrent,
                        isActiveScreen,
                        autoNext,
                        carouselState.currentPage,
                        carouselState.isScrollInProgress,
                        pagerState.isScrollInProgress,
                        activeSlideIsVideo,
                        slidePaths.size,
                        reels.size
                    ) {
                        if (isCurrent && isActiveScreen && autoNext && !activeSlideIsVideo &&
                            !carouselState.isScrollInProgress && !pagerState.isScrollInProgress
                        ) {
                            delay(3000L)
                            if (carouselState.currentPage < slidePaths.size - 1) {
                                carouselState.animateScrollToPage(carouselState.currentPage + 1)
                            } else if (reels.size > 1) {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    }

                    // Carousel video slide: wait for playback completion (endedSignal) with loop = false
                    val slideEndedBaseline = remember(
                        isCurrent,
                        isActiveScreen,
                        autoNext,
                        carouselState.currentPage,
                        activeSlidePath
                    ) {
                        endedSignal
                    }
                    LaunchedEffect(
                        endedSignal,
                        isCurrent,
                        isActiveScreen,
                        autoNext,
                        carouselState.currentPage,
                        activeSlideIsVideo,
                        slidePaths.size,
                        reels.size
                    ) {
                        if (isCurrent && isActiveScreen && autoNext && activeSlideIsVideo &&
                            endedSignal > slideEndedBaseline
                        ) {
                            if (carouselState.currentPage < slidePaths.size - 1) {
                                carouselState.animateScrollToPage(carouselState.currentPage + 1)
                            } else if (reels.size > 1) {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    }

                    HorizontalPager(
                        state = carouselState,
                        userScrollEnabled = zoomScale <= 1.02f,
                        modifier = Modifier.fillMaxSize(),
                        key = { sIdx -> "${item.id}_slide_$sIdx" }
                    ) { sIdx ->
                        val path = slidePaths.getOrNull(sIdx) ?: return@HorizontalPager
                        val isVideoSlide = File(path).extension.lowercase() in videoSlideExts
                        if (isVideoSlide && isCurrent && sIdx == carouselState.currentPage) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(VaultColors.PitchBlack),
                                contentAlignment = Alignment.Center
                            ) {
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
                                        if (view.player !== player.exoPlayer) view.player = player.exoPlayer
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            ZoomablePhotoPage(
                                filePath = path,
                                pinchToZoomEnabled = pinchToZoomEnabled,
                                onZoomChanged = { zoomed ->
                                    if (isCurrent && sIdx == carouselState.currentPage) {
                                        zoomScale = if (zoomed) 2f else 1f
                                    }
                                },
                                onSingleTap = {}
                            )
                        }
                    }
                } else {
                    LaunchedEffect(isCurrent) {
                        if (isCurrent) player.pause()
                    }
                    ZoomablePhotoPage(
                        filePath = slidePaths.firstOrNull() ?: item.localVideoPath,
                        pinchToZoomEnabled = pinchToZoomEnabled,
                        onZoomChanged = { zoomed ->
                            if (isCurrent) zoomScale = if (zoomed) 2f else 1f
                        },
                        onSingleTap = {}
                    )
                }
            } else {
                // Uncropped video page
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(VaultColors.PitchBlack),
                    contentAlignment = Alignment.Center
                ) {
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

                    val showThumb = !isCurrent || !firstFrameRendered
                    if (showThumb && item.thumbPath.isNotEmpty() && File(item.thumbPath).exists()) {
                        AsyncImage(
                            model = File(item.thumbPath),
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

                    // Center / left gesture zone: tap toggles Play/Pause directly (ZERO center overlay!)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .fillMaxWidth(0.72f)
                            .pointerInput(item.id, pinchToZoomEnabled) {
                                detectTapGestures(
                                    onTap = {
                                        val nowPlaying = player.togglePlayPause()
                                        isPaused = !nowPlaying
                                    },
                                    onDoubleTap = {
                                        if (zoomScale > 1.05f) {
                                            zoomScale = 1f
                                            zoomOffset = Offset.Zero
                                        }
                                    }
                                )
                            }
                            .then(
                                if (pinchToZoomEnabled) {
                                    Modifier.pointerInput(item.id) {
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

                    // Right-edge press-and-hold zone for 2x playback speed (NEVER triggers pause on tap!)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .fillMaxWidth(0.28f)
                            .pointerInput(item.id) {
                                detectTapGestures(
                                    onPress = {
                                        val speedJob = scope.launch {
                                            delay(180L)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            isSpeed2x = true
                                            player.setSpeed(2.0f)
                                        }
                                        tryAwaitRelease()
                                        speedJob.cancel()
                                        if (isSpeed2x) {
                                            isSpeed2x = false
                                            player.setSpeed(1.0f)
                                        }
                                    }
                                )
                            }
                    )
                }
            }
        }

        // Discreet 2x speed pill only while holding the right edge on a video
        AnimatedVisibility(
            visible = isSpeed2x && isCurrentVideo,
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

        // Bottom-right cluster:
        // - For videos: auto-hiding Play icon (only while paused) + Mute/Unmute + Three-Dot Menu (...)
        // - For photos in unified "All" feed: ONLY Three-Dot Menu (...)
        if (currentItem != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 102.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isCurrentVideo) {
                    AnimatedVisibility(
                        visible = isPaused,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        LiquidGlassIconButton(
                            onClick = {
                                player.resume()
                                isPaused = false
                            },
                            size = 40.dp,
                            fillColor = VaultColors.GlassFillStrong
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Resume",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    LiquidGlassIconButton(
                        onClick = onToggleMute,
                        size = 40.dp,
                        fillColor = VaultColors.GlassFillSubtle
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                            contentDescription = if (isMuted) "Unmute" else "Mute",
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                LiquidGlassIconButton(
                    onClick = { menuReel = currentItem },
                    size = 40.dp,
                    fillColor = VaultColors.GlassFillSubtle
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Menu",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Minimal thin draggable seekbar strictly for videos (ZERO timestamps; hidden on photos)
        if (isCurrentVideo) {
            val activeFraction = if (isScrubbing) {
                scrubFraction
            } else if (durationMs > 0L) {
                (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 78.dp)
                    .fillMaxWidth()
                    .height(20.dp)
                    .pointerInput(durationMs) {
                        detectTapGestures { offset ->
                            if (durationMs > 0L) {
                                val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val target = (f * durationMs).toLong()
                                player.seekTo(target)
                                positionMs = target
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
                        .height(if (isScrubbing) 3.5.dp else 2.dp)
                        .background(Color.White.copy(alpha = 0.22f), CircleShape)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeFraction)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.90f), CircleShape)
                    )
                }
            }
        }
    }

    // Three-Dot Menu (...) Sheet: Info, Copy Link, Save to Gallery, Move to Locked/Unlocked, Auto-Scroll Toggle (+ Delete)
    menuReel?.let { reel ->
        val isVideoMenu = reel.mediaType == MediaType.VIDEO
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
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FeedSheetItem(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    onClick = {
                        menuReel = null
                        infoReel = reel
                    }
                )
                FeedSheetItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy Link",
                    onClick = {
                        menuReel = null
                        clipboard.setText(AnnotatedString(reel.sourceUrl))
                        onCopyLink("Link copied")
                    }
                )
                FeedSheetItem(
                    icon = Icons.Rounded.Download,
                    label = "Save to Gallery",
                    onClick = {
                        menuReel = null
                        if (category == VaultCategory.NSFW) {
                            exportConfirmAction = { onSaveToGallery(reel) }
                        } else {
                            onSaveToGallery(reel)
                        }
                    }
                )
                FeedSheetItem(
                    icon = Icons.Rounded.SwapHoriz,
                    label = if (category == VaultCategory.SFW) "Move to Locked" else "Move to Unlocked",
                    onClick = {
                        menuReel = null
                        onMoveCategory(reel)
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoNext() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Scroll",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = VaultColors.TextPrimary
                        )
                        Text(
                            text = if (autoNext) "Advances automatically when finished"
                            else "Looping / staying on current item",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = autoNext,
                        onCheckedChange = { onToggleAutoNext() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = VaultColors.PitchBlack,
                            checkedTrackColor = VaultColors.TextPrimary,
                            uncheckedThumbColor = VaultColors.TextSecondary,
                            uncheckedTrackColor = Color(0xFF2C2C2E),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
                HorizontalDivider(color = config.defaultBorderColor, modifier = Modifier.padding(vertical = 4.dp))
                FeedSheetItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = if (reel.isCarousel) "Delete Carousel" else "Delete",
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

    // Media Info Sheet
    infoReel?.let { reel ->
        val isVideoInfo = reel.mediaType == MediaType.VIDEO
        val resolution = remember(reel.localVideoPath, isVideoInfo) {
            if (isVideoInfo) readVideoResolution(reel.localVideoPath) else readImageResolution(reel.localVideoPath)
        }
        val dateStr = remember(reel.createdAt) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(reel.createdAt))
        }
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { infoReel = null },
            sheetState = infoSheetState,
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary,
            scrimColor = Color.Black.copy(alpha = 0.6f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isVideoInfo) "Video Info" else "Photo Info",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary
                )
                InfoDetailRow("Title", reel.title.ifBlank { "Untitled" })
                InfoDetailRow("Source URL", reel.sourceUrl)
                InfoDetailRow("File Size", FormatUtils.formatBytes(reel.fileSizeBytes))
                InfoDetailRow("Resolution", resolution)
                InfoDetailRow("Saved", dateStr)
                Spacer(modifier = Modifier.height(12.dp))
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
private fun FeedSheetItem(
    icon: ImageVector,
    label: String,
    tint: Color = VaultColors.TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp)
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

@Composable
private fun InfoDetailRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextTertiary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = VaultColors.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun readVideoResolution(path: String): String {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (w != null && h != null) {
            if (rot == 90 || rot == 270) "${h} × ${w}" else "${w} × ${h}"
        } else {
            "Unknown"
        }
    } catch (_: Throwable) {
        "Unknown"
    } finally {
        runCatching { retriever.release() }
    }
}
