package com.onlyillegal.reelvault.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.theme.VaultColors
import java.io.File

data class PhotoSlide(
    val entity: ReelEntity,
    val filePath: String,
    val slideIndexInPost: Int,
    val totalSlidesInPost: Int
)

/**
 * Uncropped horizontal swipe viewer for single photos and multi-photo carousels.
 * Strictly renders using ContentScale.Fit in exact original aspect ratio and full downloaded resolution,
 * with pinch-to-zoom, pan when zoomed, double-tap zoom reset, and Full-Screen toggle.
 */
@Composable
fun PhotoViewerScreen(
    category: VaultCategory,
    photos: List<ReelEntity>,
    initialEntityId: String,
    pinchToZoomEnabled: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onBack: () -> Unit,
    onSaveSlideToGallery: (ReelEntity, String) -> Unit,
    onMoveCategory: (ReelEntity) -> Unit,
    onDelete: (ReelEntity) -> Unit,
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    // Flatten single photos + multi-photo carousels into clean sequential slides
    val slides = remember(photos) {
        buildList {
            photos.forEach { entity ->
                val paths = entity.allMediaPaths()
                paths.forEachIndexed { idx, path ->
                    add(PhotoSlide(entity, path, idx + 1, paths.size))
                }
            }
        }
    }

    val initialPage = remember(slides, initialEntityId) {
        slides.indexOfFirst { it.entity.id == initialEntityId }.coerceAtLeast(0)
    }

    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { slides.size.coerceAtLeast(1) }
    )

    var isZoomed by remember { mutableStateOf(false) }
    var deleteConfirmEntity by remember { mutableStateOf<ReelEntity?>(null) }
    var exportConfirmSlide by remember { mutableStateOf<PhotoSlide?>(null) }

    LaunchedEffect(exportConfirmSlide) {
        onNsfwExportConfirmChange(exportConfirmSlide != null)
    }

    val currentSlide = slides.getOrNull(pagerState.currentPage)

    if (slides.isEmpty() || currentSlide == null) {
        onBack()
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.PitchBlack)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isZoomed,
            modifier = Modifier.fillMaxSize(),
            key = { idx -> slides.getOrNull(idx)?.let { "${it.entity.id}_${it.slideIndexInPost}" } ?: "slide_$idx" }
        ) { page ->
            val slide = slides.getOrNull(page) ?: return@HorizontalPager
            ZoomablePhotoPage(
                filePath = slide.filePath,
                pinchToZoomEnabled = pinchToZoomEnabled,
                onZoomChanged = { zoomed ->
                    if (page == pagerState.currentPage) isZoomed = zoomed
                },
                onSingleTap = {
                    if (isFullscreen) onToggleFullscreen()
                }
            )
        }

        // Top Bar: Back + Slide counter + Full-Screen toggle
        AnimatedVisibility(
            visible = !isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    onClick = onBack,
                    size = 40.dp,
                    fillColor = VaultColors.GlassFillSubtle
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (currentSlide.totalSlidesInPost > 1) {
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        fillColor = VaultColors.GlassFillStrong
                    ) {
                        Text(
                            text = "${currentSlide.slideIndexInPost} / ${currentSlide.totalSlidesInPost}",
                            style = MaterialTheme.typography.labelMedium,
                            color = VaultColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                LiquidGlassIconButton(
                    onClick = onToggleFullscreen,
                    size = 40.dp,
                    fillColor = VaultColors.GlassFillSubtle
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = "Full Screen",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Compact Full-Screen restore chip when hidden
        AnimatedVisibility(
            visible = isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 14.dp)
        ) {
            LiquidGlassIconButton(
                onClick = onToggleFullscreen,
                size = 38.dp,
                fillColor = VaultColors.GlassFillSubtle
            ) {
                Icon(
                    imageVector = Icons.Rounded.FullscreenExit,
                    contentDescription = "Exit Full Screen",
                    tint = VaultColors.TextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Bottom metadata & action rail (hidden in full screen)
        AnimatedVisibility(
            visible = !isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 92.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = if (category == VaultCategory.NSFW) "Private photo" else currentSlide.entity.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${currentSlide.entity.platform}  •  ${FormatUtils.formatBytes(File(currentSlide.filePath).length())}",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidGlassIconButton(
                        onClick = {
                            if (category == VaultCategory.NSFW) {
                                exportConfirmSlide = currentSlide
                            } else {
                                onSaveSlideToGallery(currentSlide.entity, currentSlide.filePath)
                            }
                        },
                        size = 44.dp,
                        fillColor = VaultColors.GlassFillSubtle,
                        borderColor = if (currentSlide.entity.savedToGallery) {
                            VaultColors.SavedCheck.copy(alpha = 0.55f)
                        } else null
                    ) {
                        Icon(
                            imageVector = if (currentSlide.entity.savedToGallery) Icons.Rounded.Check
                            else Icons.Rounded.Download,
                            contentDescription = "Save to Gallery",
                            tint = if (currentSlide.entity.savedToGallery) VaultColors.SavedCheck else VaultColors.TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    LiquidGlassIconButton(
                        onClick = { onMoveCategory(currentSlide.entity) },
                        size = 44.dp,
                        fillColor = VaultColors.GlassFillSubtle
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "Move Category",
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    LiquidGlassIconButton(
                        onClick = { deleteConfirmEntity = currentSlide.entity },
                        size = 44.dp,
                        fillColor = VaultColors.GlassFillSubtle
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete",
                            tint = VaultColors.SubtleDanger,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }

    exportConfirmSlide?.let { slide ->
        GlassConfirmDialog(
            title = "Export private photo?",
            message = "This copies the exact original untouched file to public Pictures/ReelVault.",
            confirmLabel = "Export",
            onCancel = { exportConfirmSlide = null },
            onConfirm = {
                exportConfirmSlide = null
                onSaveSlideToGallery(slide.entity, slide.filePath)
            }
        )
    }

    deleteConfirmEntity?.let { entity ->
        GlassConfirmDialog(
            title = if (entity.isCarousel) "Delete entire carousel?" else "Delete photo?",
            message = "This permanently removes the offline copy from your vault.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { deleteConfirmEntity = null },
            onConfirm = {
                deleteConfirmEntity = null
                onDelete(entity)
            }
        )
    }
}

@Composable
private fun ZoomablePhotoPage(
    filePath: String,
    pinchToZoomEnabled: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    var scale by remember(filePath) { mutableFloatStateOf(1f) }
    var offset by remember(filePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.02f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.PitchBlack)
            .pointerInput(filePath, pinchToZoomEnabled) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (pinchToZoomEnabled) {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    }
                )
            }
            .then(
                if (pinchToZoomEnabled) {
                    Modifier.pointerInput(filePath) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val pointerCount = event.changes.count { it.pressed }

                                // Only intercept when pinching (2+ fingers) OR already zoomed in
                                if (pointerCount >= 2 || scale > 1.02f) {
                                    val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                    val maxX = (size.width * (newScale - 1f)) / 2f
                                    val maxY = (size.height * (newScale - 1f)) / 2f
                                    val nextOffset = if (newScale <= 1.01f) {
                                        Offset.Zero
                                    } else {
                                        Offset(
                                            x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                            y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                        )
                                    }
                                    scale = newScale
                                    offset = nextOffset
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (File(filePath).exists()) {
            AsyncImage(
                model = File(filePath),
                contentDescription = null,
                // Strict uncropped original aspect ratio at full downloaded resolution
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}
