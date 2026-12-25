package com.onlyillegal.reelvault.ui.screens

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.components.RenameAndTagsDialog
import com.onlyillegal.reelvault.ui.components.TagChipsRow
import com.onlyillegal.reelvault.ui.player.PooledReelPlayer
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WATCH_SPEEDS = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * YouTube-style Watch Screen for horizontal (long) videos with a Fullscreen Landscape player.
 * - Portrait: pinned 16:9 ExoPlayer at top + title/meta/actions + scrollable "Up Next / More Videos"
 * - Landscape: immersive fullscreen with brightness drag (left), volume drag (right), Fit/Zoom, lock-controls
 * - No Picture-in-Picture (PiP).
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoWatchScreen(
    category: VaultCategory,
    videos: List<ReelEntity>,
    initialVideoId: String,
    player: PooledReelPlayer,
    isMuted: Boolean,
    isFullscreenLandscape: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSavePosition: (id: String, posMs: Long) -> Unit,
    onSaveToGallery: (ReelEntity) -> Unit,
    onMoveCategory: (ReelEntity) -> Unit,
    onDelete: (ReelEntity) -> Unit,
    onCopyLink: (String) -> Unit,
    onRenameAndTags: (id: String, title: String, tags: String) -> Unit = { _, _, _ -> },
    onMarkWatched: (ReelEntity) -> Unit,
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val density = LocalDensity.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val clipboard = LocalClipboardManager.current
    val config = LocalGlassConfig.current

    var activeVideoId by remember(initialVideoId) { mutableStateOf(initialVideoId) }
    val activeVideo = remember(videos, activeVideoId) {
        videos.firstOrNull { it.id == activeVideoId } ?: videos.firstOrNull()
    }
    val upNextVideos = remember(videos, activeVideo?.id) {
        if (activeVideo == null) emptyList() else videos.filter { it.id != activeVideo.id }
    }

    val isPlaying by player.isPlaying.collectAsState()
    val endedSignal by player.endedSignal.collectAsState()

    // Keep screen awake while video is actively playing
    DisposableEffect(view, isPlaying) {
        view.keepScreenOn = isPlaying
        onDispose { view.keepScreenOn = false }
    }

    var showOverlay by remember { mutableStateOf(true) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var controlsLocked by remember { mutableStateOf(false) }
    var zoomMode by remember { mutableStateOf(false) } // false = FIT, true = ZOOM
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var retrieverDurationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var seekFeedbackTick by remember { mutableIntStateOf(0) }

    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it > 0f } ?: 0.5f
        )
    }
    var volumeLevel by remember {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableFloatStateOf(cur.toFloat() / max.toFloat())
    }
    var hudLabel by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var hudTick by remember { mutableIntStateOf(0) }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExportConfirm by remember { mutableStateOf(false) }
    var showRenameTagsDialog by remember { mutableStateOf(false) }
    var pendingResumeAppliedForId by remember { mutableStateOf<String?>(null) }
    var resetPositionOnDispose by remember { mutableStateOf(false) }

    LaunchedEffect(showExportConfirm) {
        onNsfwExportConfirmChange(showExportConfirm)
    }

    val latestActiveId by rememberUpdatedState(activeVideo?.id)
    val latestOnSavePosition by rememberUpdatedState(onSavePosition)
    val latestResetOnDispose by rememberUpdatedState(resetPositionOnDispose)

    fun persistCurrentPosition(overrideZero: Boolean = false) {
        val id = latestActiveId ?: return
        val pos = if (overrideZero) 0L else player.exoPlayer.currentPosition.coerceAtLeast(0L)
        latestOnSavePosition(id, pos)
    }

    fun switchVideo(next: ReelEntity) {
        if (next.id == activeVideo?.id) return
        persistCurrentPosition(overrideZero = false)
        resetPositionOnDispose = false
        pendingResumeAppliedForId = null
        activeVideoId = next.id
        showOverlay = true
        overlayTick++
    }

    BackHandler(enabled = true) {
        if (isFullscreenLandscape) {
            onFullscreenChange(false)
        } else {
            persistCurrentPosition(overrideZero = resetPositionOnDispose)
            onBack()
        }
    }

    // Start playback & resume from lastPositionMs when opening/switching videos
    LaunchedEffect(activeVideo?.id, activeVideo?.localVideoPath, isMuted) {
        val video = activeVideo ?: return@LaunchedEffect
        resetPositionOnDispose = false
        player.playLocalFile(
            path = video.localVideoPath,
            loop = false,
            muted = isMuted
        )
        player.setSpeed(playbackSpeed)
        if (pendingResumeAppliedForId != video.id) {
            pendingResumeAppliedForId = video.id
            val resumeTarget = video.lastPositionMs
            val knownDur = video.durationMs
            if (resumeTarget > 1000L && (knownDur <= 0L || resumeTarget < knownDur - 2000L)) {
                player.seekTo(resumeTarget)
                positionMs = resumeTarget
            } else {
                positionMs = 0L
            }
        }
        onMarkWatched(video)
    }

    // Fallback duration via MediaMetadataRetriever when item.durationMs is missing
    LaunchedEffect(activeVideo?.id, activeVideo?.localVideoPath) {
        retrieverDurationMs = 0L
        val video = activeVideo ?: return@LaunchedEffect
        if (video.durationMs <= 0L) {
            val probed = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(video.localVideoPath)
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

    // Reset lastPositionMs to 0 when playback reaches the end
    val watchEndedBaseline = remember(activeVideo?.id) { endedSignal }
    LaunchedEffect(endedSignal, activeVideo?.id) {
        val video = activeVideo ?: return@LaunchedEffect
        if (endedSignal > watchEndedBaseline) {
            resetPositionOnDispose = true
            onSavePosition(video.id, 0L)
            positionMs = 0L
            showOverlay = true
        }
    }

    // Track position & save progress roughly every 5 seconds
    LaunchedEffect(activeVideo?.id, retrieverDurationMs) {
        var elapsedTicks = 0
        while (activeVideo != null) {
            val d = player.exoPlayer.duration
            durationMs = when {
                d != C.TIME_UNSET && d > 0L -> d
                activeVideo.durationMs > 0L -> activeVideo.durationMs
                retrieverDurationMs > 0L -> retrieverDurationMs
                else -> 0L
            }
            if (!isScrubbing) {
                positionMs = player.exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            elapsedTicks++
            if (elapsedTicks >= 20 && player.exoPlayer.isPlaying) { // 20 * 250ms = 5s
                elapsedTicks = 0
                val cur = player.exoPlayer.currentPosition.coerceAtLeast(0L)
                if (durationMs <= 0L || cur < durationMs - 1500L) {
                    resetPositionOnDispose = false
                    onSavePosition(activeVideo.id, cur)
                }
            }
            delay(250L)
        }
    }

    // Auto-hide overlay after 3s while playing
    LaunchedEffect(showOverlay, overlayTick, isPlaying, isScrubbing, controlsLocked, showSpeedSheet, showMenuSheet) {
        if (showOverlay && isPlaying && !isScrubbing && !controlsLocked && !showSpeedSheet && !showMenuSheet) {
            delay(3000L)
            showOverlay = false
        }
    }

    LaunchedEffect(seekFeedbackTick) {
        if (seekFeedback != null) {
            delay(650L)
            seekFeedback = null
        }
    }

    LaunchedEffect(hudTick) {
        if (hudLabel != null) {
            delay(800L)
            hudLabel = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            persistCurrentPosition(overrideZero = latestResetOnDispose)
            player.setSpeed(1.0f)
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
            }
        }
    }

    if (activeVideo == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VaultColors.PitchBlack),
            contentAlignment = Alignment.Center
        ) {
            Text("No video selected", color = VaultColors.TextSecondary)
        }
        return
    }

    val resizeMode = if (isFullscreenLandscape && zoomMode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    val swipeFullscreenThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }

    fun seekRelative(deltaMs: Long) {
        val exoDur = player.exoPlayer.duration
        val dur = when {
            durationMs > 0L -> durationMs
            exoDur != C.TIME_UNSET && exoDur > 0L -> exoDur
            else -> 0L
        }
        val cur = player.exoPlayer.currentPosition.coerceAtLeast(0L)
        val target = if (dur > 0L) (cur + deltaMs).coerceIn(0L, dur) else (cur + deltaMs).coerceAtLeast(0L)
        player.seekTo(target)
        positionMs = target
        resetPositionOnDispose = false
        seekFeedback = if (deltaMs > 0L) "+10s" else "-10s"
        seekFeedbackTick++
        overlayTick++
    }

    @Composable
    fun PlayerSurfaceBox(modifier: Modifier) {
        Box(
            modifier = modifier.background(VaultColors.PitchBlack)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        this.resizeMode = resizeMode
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        this.player = player.exoPlayer
                    }
                },
                update = { view ->
                    view.resizeMode = resizeMode
                    if (view.player !== player.exoPlayer) view.player = player.exoPlayer
                },
                modifier = Modifier.fillMaxSize()
            )

            // Side gesture zones (double-tap ±10s, tap to toggle overlay)
            Row(modifier = Modifier.fillMaxSize()) {
                // Left outer zone (-10s double-tap)
                Box(
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                        .pointerInput(controlsLocked, durationMs) {
                            detectTapGestures(
                                onTap = {
                                    showOverlay = !showOverlay
                                    if (showOverlay) overlayTick++
                                },
                                onDoubleTap = {
                                    if (!controlsLocked) seekRelative(-10_000L)
                                }
                            )
                        }
                )
                // Main center zone: instant single-tap toggle (no ~300ms onDoubleTap wait!) + swipe up/down fullscreen
                Box(
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .padding(bottom = 44.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    showOverlay = !showOverlay
                                    if (showOverlay) overlayTick++
                                }
                            )
                        }
                        .pointerInput(isFullscreenLandscape, controlsLocked, swipeFullscreenThresholdPx) {
                            var dragTotal = 0f
                            var triggered = false
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragTotal = 0f
                                    triggered = false
                                },
                                onDragEnd = { dragTotal = 0f },
                                onDragCancel = { dragTotal = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    if (controlsLocked || triggered) return@detectVerticalDragGestures
                                    dragTotal += dragAmount
                                    if (!isFullscreenLandscape && dragTotal < -swipeFullscreenThresholdPx) {
                                        triggered = true
                                        onFullscreenChange(true)
                                        overlayTick++
                                    } else if (isFullscreenLandscape && dragTotal > swipeFullscreenThresholdPx) {
                                        triggered = true
                                        onFullscreenChange(false)
                                        overlayTick++
                                    }
                                }
                            )
                        }
                )
                // Right outer zone (+10s double-tap)
                Box(
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                        .pointerInput(controlsLocked, durationMs) {
                            detectTapGestures(
                                onTap = {
                                    showOverlay = !showOverlay
                                    if (showOverlay) overlayTick++
                                },
                                onDoubleTap = {
                                    if (!controlsLocked) seekRelative(10_000L)
                                }
                            )
                        }
                )
            }

            // Fullscreen landscape vertical drag zones: Brightness (left), Volume (right)
            if (isFullscreenLandscape && !controlsLocked) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth(0.22f)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val delta = -dragAmount / size.height.coerceAtLeast(1).toFloat()
                                val next = (brightnessLevel + delta * 1.4f).coerceIn(0.05f, 1.0f)
                                brightnessLevel = next
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    lp.screenBrightness = next
                                    win.attributes = lp
                                }
                                hudLabel = "Brightness" to next
                                hudTick++
                            }
                        }
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .fillMaxWidth(0.22f)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val delta = -dragAmount / size.height.coerceAtLeast(1).toFloat()
                                val next = (volumeLevel + delta * 1.4f).coerceIn(0f, 1f)
                                volumeLevel = next
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                audioManager.setStreamVolume(
                                    AudioManager.STREAM_MUSIC,
                                    (next * maxVol).toInt().coerceIn(0, maxVol),
                                    0
                                )
                                hudLabel = "Volume" to next
                                hudTick++
                            }
                        }
                )
            }

            // Double-tap ±10s feedback pill
            AnimatedVisibility(
                visible = seekFeedback != null,
                enter = fadeIn(animationSpec = tween(110)),
                exit = fadeOut(animationSpec = tween(110)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                LiquidGlassSurface(
                    shape = RoundedCornerShape(18.dp),
                    fillColor = VaultColors.GlassFillStrong
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (seekFeedback?.startsWith("+") == true) Icons.Rounded.FastForward
                            else Icons.Rounded.FastRewind,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = seekFeedback.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }
                }
            }

            // Brightness / Volume HUD bar (landscape drags)
            AnimatedVisibility(
                visible = hudLabel != null && isFullscreenLandscape,
                enter = fadeIn(animationSpec = tween(110)),
                exit = fadeOut(animationSpec = tween(110)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
            ) {
                hudLabel?.let { (label, level) ->
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        fillColor = VaultColors.GlassFillStrong
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (label == "Brightness") Icons.Rounded.BrightnessHigh
                                else Icons.Rounded.VolumeUp,
                                contentDescription = label,
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "${(level * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Controls overlay (when locked, show only Unlock pill on tap)
            AnimatedVisibility(
                visible = showOverlay && controlsLocked && isFullscreenLandscape,
                enter = fadeIn(animationSpec = tween(110)),
                exit = fadeOut(animationSpec = tween(110)),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
            ) {
                LiquidGlassSurface(
                    modifier = Modifier.clickable {
                        controlsLocked = false
                        overlayTick++
                    },
                    shape = RoundedCornerShape(20.dp),
                    fillColor = VaultColors.GlassFillStrong,
                    borderColor = config.specularBorderColor
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "Unlock controls",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Unlock",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showOverlay && !controlsLocked,
                enter = fadeIn(animationSpec = tween(110)),
                exit = fadeOut(animationSpec = tween(110)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.62f),
                                    Color.Black.copy(alpha = 0.16f),
                                    Color.Black.copy(alpha = 0.72f)
                                )
                            )
                        )
                ) {
                    // Top bar: Back, title (landscape), speed picker, Fit/Zoom & Lock (landscape), info button
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (isFullscreenLandscape) onFullscreenChange(false)
                                    else {
                                        persistCurrentPosition(overrideZero = resetPositionOnDispose)
                                        onBack()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (isFullscreenLandscape) {
                            Text(
                                text = activeVideo.title.ifBlank { activeVideo.platform },
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }

                        // Speed pill
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                .clickable {
                                    showSpeedSheet = true
                                    overlayTick++
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = formatSpeedLabel(playbackSpeed),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }

                        if (isFullscreenLandscape) {
                            Spacer(modifier = Modifier.width(6.dp))
                            // Fit / Zoom toggle
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                    .clickable {
                                        zoomMode = !zoomMode
                                        overlayTick++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.AspectRatio,
                                        contentDescription = "Toggle Fit/Zoom",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (zoomMode) "Zoom" else "Fit",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            // Lock controls toggle
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        controlsLocked = true
                                        showOverlay = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Lock controls",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))
                        // Info / menu button ("i")
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    showMenuSheet = true
                                    overlayTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = "Info and actions",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Center Play / Pause
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .clickable {
                                player.togglePlayPause()
                                overlayTick++
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    // Bottom bar: timestamps + draggable seekbar + Enter/Exit Fullscreen button
                    val activeFraction = if (isScrubbing) {
                        scrubFraction
                    } else if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = FormatUtils.formatDuration(
                                if (isScrubbing) (scrubFraction * durationMs).toLong() else positionMs
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                                .pointerInput(durationMs) {
                                    detectTapGestures { offset ->
                                        if (durationMs > 0L) {
                                            val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            val target = (f * durationMs).toLong()
                                            player.seekTo(target)
                                            positionMs = target
                                            resetPositionOnDispose = false
                                            overlayTick++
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
                                                resetPositionOnDispose = false
                                            }
                                            isScrubbing = false
                                            overlayTick++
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
                                    .height(if (isScrubbing) 4.dp else 2.5.dp)
                                    .background(Color.White.copy(alpha = 0.28f), CircleShape)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(activeFraction)
                                        .fillMaxHeight()
                                        .background(VaultColors.SubtleDanger, CircleShape)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = FormatUtils.formatDuration(durationMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    onFullscreenChange(!isFullscreenLandscape)
                                    overlayTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isFullscreenLandscape) Icons.Rounded.FullscreenExit
                                else Icons.Rounded.Fullscreen,
                                contentDescription = if (isFullscreenLandscape) "Exit fullscreen" else "Enter fullscreen",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isFullscreenLandscape) {
        PlayerSurfaceBox(modifier = Modifier.fillMaxSize())
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(config.canvasColor)
                .statusBarsPadding()
        ) {
            // Top pinned 16:9 player
            PlayerSurfaceBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            )

            // Below player: metadata, action row, and scrollable "Up Next / More Videos"
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = activeVideo.title.ifBlank { "Untitled video" },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = VaultColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val dateStr = remember(activeVideo.createdAt) {
                            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(activeVideo.createdAt))
                        }
                        val meta = buildString {
                            append(activeVideo.platform)
                            append(" · ")
                            append(dateStr)
                            if (activeVideo.width > 0 && activeVideo.height > 0) {
                                append(" · ${activeVideo.width}×${activeVideo.height}")
                            }
                            if (activeVideo.fileSizeBytes > 0L) {
                                append(" · ${FormatUtils.formatBytes(activeVideo.fileSizeBytes)}")
                            }
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextSecondary
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Compact action row: Info, Copy Link, Save, Move, Delete
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            WatchActionButton(
                                icon = Icons.Rounded.Info,
                                label = "Info",
                                onClick = { showInfoSheet = true }
                            )
                            WatchActionButton(
                                icon = Icons.Rounded.ContentCopy,
                                label = "Copy Link",
                                onClick = {
                                    clipboard.setText(AnnotatedString(activeVideo.sourceUrl))
                                    onCopyLink("Link copied")
                                }
                            )
                            WatchActionButton(
                                icon = Icons.Rounded.Download,
                                label = "Save",
                                onClick = {
                                    if (category == VaultCategory.NSFW) showExportConfirm = true
                                    else onSaveToGallery(activeVideo)
                                }
                            )
                            WatchActionButton(
                                icon = Icons.Rounded.SwapHoriz,
                                label = "Move",
                                onClick = {
                                    persistCurrentPosition(overrideZero = false)
                                    onMoveCategory(activeVideo)
                                }
                            )
                            WatchActionButton(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Delete",
                                tint = VaultColors.SubtleDanger,
                                onClick = { showDeleteConfirm = true }
                            )
                        }
                    }
                    HorizontalDivider(color = config.defaultBorderColor)
                }

                item {
                    Text(
                        text = if (upNextVideos.isEmpty()) "No other videos in this vault" else "Up Next / More Videos",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (upNextVideos.isEmpty()) VaultColors.TextTertiary else VaultColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }

                items(
                    items = upNextVideos,
                    key = { "upnext_${it.id}" }
                ) { next ->
                    UpNextVideoRow(
                        reel = next,
                        onClick = { switchVideo(next) }
                    )
                }
            }
        }
    }

    // Speed picker sheet
    if (showSpeedSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSpeedSheet = false },
            sheetState = sheetState,
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary,
            scrimColor = Color.Black.copy(alpha = 0.6f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Playback Speed",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                WATCH_SPEEDS.forEach { spd ->
                    val selected = spd == playbackSpeed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                playbackSpeed = spd
                                player.setSpeed(spd)
                                showSpeedSheet = false
                                overlayTick++
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatSpeedLabel(spd),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = VaultColors.TextPrimary
                        )
                        if (selected) {
                            Text(
                                text = "Active",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextSecondary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    // Info/menu sheet triggered by "i" button on player overlay
    if (showMenuSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMenuSheet = false },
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
                WatchSheetItem(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    onClick = {
                        showMenuSheet = false
                        showInfoSheet = true
                    }
                )
                WatchSheetItem(
                    icon = Icons.Rounded.Edit,
                    label = "Rename & Tags",
                    onClick = {
                        showMenuSheet = false
                        showRenameTagsDialog = true
                    }
                )
                WatchSheetItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy Link",
                    onClick = {
                        showMenuSheet = false
                        clipboard.setText(AnnotatedString(activeVideo.sourceUrl))
                        onCopyLink("Link copied")
                    }
                )
                WatchSheetItem(
                    icon = Icons.Rounded.Download,
                    label = "Save to Gallery",
                    onClick = {
                        showMenuSheet = false
                        if (category == VaultCategory.NSFW) showExportConfirm = true
                        else onSaveToGallery(activeVideo)
                    }
                )
                WatchSheetItem(
                    icon = Icons.Rounded.SwapHoriz,
                    label = if (category == VaultCategory.SFW) "Move to Locked" else "Move to Unlocked",
                    onClick = {
                        showMenuSheet = false
                        persistCurrentPosition(overrideZero = false)
                        onMoveCategory(activeVideo)
                    }
                )
                HorizontalDivider(color = config.defaultBorderColor, modifier = Modifier.padding(vertical = 4.dp))
                WatchSheetItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = VaultColors.SubtleDanger,
                    onClick = {
                        showMenuSheet = false
                        showDeleteConfirm = true
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (showInfoSheet) {
        val dateStr = remember(activeVideo.createdAt) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(activeVideo.createdAt))
        }
        val resStr = if (activeVideo.width > 0 && activeVideo.height > 0) {
            "${activeVideo.width} × ${activeVideo.height}"
        } else "Unknown"
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            sheetState = sheetState,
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
                    text = "Video Info",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary
                )
                WatchInfoRow("Title", activeVideo.title.ifBlank { "Untitled" })
                TagChipsRow(activeVideo.tags)
                WatchInfoRow("Platform", activeVideo.platform)
                WatchInfoRow("Source URL", activeVideo.sourceUrl)
                WatchInfoRow("File Size", FormatUtils.formatBytes(activeVideo.fileSizeBytes))
                WatchInfoRow("Resolution", resStr)
                WatchInfoRow("Saved", dateStr)
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showRenameTagsDialog) {
        RenameAndTagsDialog(
            initialTitle = activeVideo.title,
            initialTags = activeVideo.tags,
            onDismiss = { showRenameTagsDialog = false },
            onSave = { newTitle, newTags ->
                showRenameTagsDialog = false
                onRenameAndTags(activeVideo.id, newTitle, newTags)
            }
        )
    }

    if (showExportConfirm) {
        GlassConfirmDialog(
            title = "Export private video?",
            message = "This copies the exact original file into public Movies/ReelVault.",
            confirmLabel = "Export",
            onCancel = { showExportConfirm = false },
            onConfirm = {
                showExportConfirm = false
                onSaveToGallery(activeVideo)
            }
        )
    }

    if (showDeleteConfirm) {
        GlassConfirmDialog(
            title = "Delete video?",
            message = "This permanently removes the offline copy from your vault.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                val target = activeVideo
                val nextCandidate = upNextVideos.firstOrNull()
                onDelete(target)
                if (nextCandidate != null) {
                    activeVideoId = nextCandidate.id
                } else {
                    onFullscreenChange(false)
                    onBack()
                }
            }
        )
    }
}

@Composable
private fun UpNextVideoRow(
    reel: ReelEntity,
    onClick: () -> Unit
) {
    val previewPath = reel.thumbPath.ifBlank { reel.localVideoPath }
    val dateStr = remember(reel.createdAt) {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(reel.createdAt))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(142.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0E0E10))
        ) {
            if (previewPath.isNotEmpty() && File(previewPath).exists()) {
                AsyncImage(
                    model = File(previewPath),
                    contentDescription = reel.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (reel.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = FormatUtils.formatDuration(reel.durationMs),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                        color = Color.White
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = reel.title.ifBlank { "Untitled video" },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = VaultColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${reel.platform} · $dateStr",
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WatchActionButton(
    icon: ImageVector,
    label: String,
    tint: Color = VaultColors.TextPrimary,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = tint
        )
    }
}

@Composable
private fun WatchSheetItem(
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
private fun WatchInfoRow(label: String, value: String) {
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

private fun formatSpeedLabel(speed: Float): String = when (speed) {
    0.5f -> "0.5×"
    1.0f -> "1×"
    1.25f -> "1.25×"
    1.5f -> "1.5×"
    2.0f -> "2×"
    else -> "${speed}×"
}
