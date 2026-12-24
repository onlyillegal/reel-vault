package com.onlyillegal.reelvault.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PhotoSlide(
    val entity: ReelEntity,
    val filePath: String,
    val slideIndexInPost: Int,
    val totalSlidesInPost: Int
)

/**
 * Ultra-minimal uncropped horizontal swipe viewer for single photos and multi-photo carousels.
 * Strictly renders using ContentScale.Fit on pure #000000 canvas with pinch-to-zoom and ONLY
 * the bottom-right three-dot menu (matching the video player UI).
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    onCopyLink: (String) -> Unit,
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val config = LocalGlassConfig.current
    val clipboard = LocalClipboardManager.current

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
    var menuSlide by remember { mutableStateOf<PhotoSlide?>(null) }
    var infoSlide by remember { mutableStateOf<PhotoSlide?>(null) }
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

        // Identical minimal chrome to video player: ONLY the three-dot menu remains
        LiquidGlassIconButton(
            onClick = { menuSlide = currentSlide },
            size = 40.dp,
            fillColor = VaultColors.GlassFillSubtle,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 102.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = "Menu",
                tint = VaultColors.TextPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
    }

    menuSlide?.let { slide ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { menuSlide = null },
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
                PhotoSheetItem(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    onClick = {
                        menuSlide = null
                        infoSlide = slide
                    }
                )
                PhotoSheetItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy Link",
                    onClick = {
                        menuSlide = null
                        clipboard.setText(AnnotatedString(slide.entity.sourceUrl))
                        onCopyLink("Link copied")
                    }
                )
                PhotoSheetItem(
                    icon = Icons.Rounded.Download,
                    label = "Save to Gallery",
                    onClick = {
                        menuSlide = null
                        if (category == VaultCategory.NSFW) {
                            exportConfirmSlide = slide
                        } else {
                            onSaveSlideToGallery(slide.entity, slide.filePath)
                        }
                    }
                )
                PhotoSheetItem(
                    icon = Icons.Rounded.SwapHoriz,
                    label = if (category == VaultCategory.SFW) "Move to Locked" else "Move to Unlocked",
                    onClick = {
                        menuSlide = null
                        onMoveCategory(slide.entity)
                    }
                )
                HorizontalDivider(color = config.defaultBorderColor, modifier = Modifier.padding(vertical = 4.dp))
                PhotoSheetItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = if (slide.entity.isCarousel) "Delete Carousel" else "Delete",
                    tint = VaultColors.SubtleDanger,
                    onClick = {
                        menuSlide = null
                        deleteConfirmEntity = slide.entity
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    infoSlide?.let { slide ->
        val resolution = remember(slide.filePath) { readImageResolution(slide.filePath) }
        val dateStr = remember(slide.entity.createdAt) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(slide.entity.createdAt))
        }
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { infoSlide = null },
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
                    text = if (slide.totalSlidesInPost > 1) "Photo Info (${slide.slideIndexInPost}/${slide.totalSlidesInPost})" else "Photo Info",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary
                )
                PhotoInfoRow("Title", slide.entity.title.ifBlank { "Untitled" })
                PhotoInfoRow("Source URL", slide.entity.sourceUrl)
                PhotoInfoRow("File Size", FormatUtils.formatBytes(File(slide.filePath).length()))
                PhotoInfoRow("Resolution", resolution)
                PhotoInfoRow("Saved", dateStr)
                Spacer(modifier = Modifier.height(12.dp))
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
internal fun ZoomablePhotoPage(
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

@Composable
private fun PhotoSheetItem(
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
private fun PhotoInfoRow(label: String, value: String) {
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

internal fun readImageResolution(path: String): String {
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight}" else "Unknown"
    }.getOrDefault("Unknown")
}
