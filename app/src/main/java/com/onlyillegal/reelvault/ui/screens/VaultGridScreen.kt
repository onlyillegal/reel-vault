package com.onlyillegal.reelvault.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.MediaFilter
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

/**
 * Bottom-anchored media grid (reverseLayout = true so newest items appear at the bottom,
 * scrolling upward for older items) with in-vault horizontal swiping between All / Videos / Photos.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultGridScreen(
    category: VaultCategory,
    allItems: List<ReelEntity>,
    columns: Int,
    showBadges: Boolean,
    activeFilter: MediaFilter,
    onFilterChange: (MediaFilter) -> Unit,
    onOpenItem: (ReelEntity) -> Unit,
    onBatchSaveToGallery: (List<ReelEntity>) -> Unit,
    onBatchMoveCategory: (List<ReelEntity>) -> Unit,
    onBatchDelete: (List<ReelEntity>) -> Unit,
    onLoadMore: () -> Unit = {},
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val config = LocalGlassConfig.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val filters = remember { listOf(MediaFilter.ALL, MediaFilter.VIDEOS, MediaFilter.PHOTOS) }
    val initialPage = filters.indexOf(activeFilter).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { filters.size })

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showBatchExportConfirm by remember { mutableStateOf(false) }

    // Keep chip filter synced with horizontal pager swiping strictly within this vault
    LaunchedEffect(pagerState.currentPage) {
        val currentFilter = filters.getOrElse(pagerState.currentPage) { MediaFilter.ALL }
        if (currentFilter != activeFilter) {
            onFilterChange(currentFilter)
        }
    }

    val videosOnly = remember(allItems) { allItems.filter { it.mediaType == MediaType.VIDEO } }
    val photosOnly = remember(allItems) { allItems.filter { it.mediaType == MediaType.PHOTO } }
    val currentPageItems = when (filters.getOrElse(pagerState.currentPage) { MediaFilter.ALL }) {
        MediaFilter.ALL -> allItems
        MediaFilter.VIDEOS -> videosOnly
        MediaFilter.PHOTOS -> photosOnly
    }

    val inSelectionMode = selectedIds.isNotEmpty()

    LaunchedEffect(showBatchExportConfirm) {
        onNsfwExportConfirmChange(showBatchExportConfirm)
    }

    val selectedItems = remember(selectedIds, allItems) {
        allItems.filter { it.id in selectedIds }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(config.canvasColor)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (category == VaultCategory.NSFW) Icons.Rounded.Lock
                        else Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (inSelectionMode) "${selectedIds.size} selected" else "${currentPageItems.size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = VaultColors.TextPrimary
                    )
                }

                if (inSelectionMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .height(34.dp)
                                .clickable {
                                    selectedIds = if (selectedIds.size == currentPageItems.size) {
                                        emptySet()
                                    } else {
                                        currentPageItems.map { it.id }.toSet()
                                    }
                                },
                            shape = RoundedCornerShape(17.dp),
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Text(
                                text = if (selectedIds.size == currentPageItems.size) "None" else "All",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        LiquidGlassIconButton(
                            onClick = { selectedIds = emptySet() },
                            size = 34.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // In-vault filter chips synced with HorizontalPager (All / Videos / Photos)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEachIndexed { idx, filter ->
                    val label = when (filter) {
                        MediaFilter.ALL -> "All"
                        MediaFilter.VIDEOS -> "Videos"
                        MediaFilter.PHOTOS -> "Photos"
                    }
                    FilterChipPill(
                        label = label,
                        selected = pagerState.currentPage == idx,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        }
                    )
                }
            }

            // HorizontalPager strictly inside the active vault (never crosses SFW <-> Locked)
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !inSelectionMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val pageFilter = filters.getOrElse(page) { MediaFilter.ALL }
                val pageItems = when (pageFilter) {
                    MediaFilter.ALL -> allItems
                    MediaFilter.VIDEOS -> videosOnly
                    MediaFilter.PHOTOS -> photosOnly
                }

                if (pageItems.isEmpty()) {
                    LaunchedEffect(pageFilter, pageItems.size, allItems.size) {
                        if (pageFilter != MediaFilter.ALL && allItems.isNotEmpty()) {
                            onLoadMore()
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when (pageFilter) {
                                MediaFilter.ALL -> if (category == VaultCategory.NSFW) "No private items" else "Vault is empty"
                                MediaFilter.VIDEOS -> "No videos"
                                MediaFilter.PHOTOS -> "No photos"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = VaultColors.TextSecondary
                        )
                    }
                } else {
                    // Bottom-anchored LazyVerticalGrid: newest items (index 0) sit at the bottom;
                    // scrolling upward reveals older items and prefetches the next batch seamlessly.
                    val gridState = rememberLazyGridState()
                    LaunchedEffect(gridState, pageItems.size) {
                        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                            .distinctUntilChanged()
                            .collect { lastVisible ->
                                if (pageItems.isNotEmpty() && lastVisible >= pageItems.size - 4) {
                                    onLoadMore()
                                }
                            }
                    }

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(columns.coerceIn(2, 4)),
                        reverseLayout = true,
                        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 8.dp, bottom = 108.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = pageItems,
                            key = { it.id },
                            contentType = { it.mediaType }
                        ) { item ->
                            val isSelected = item.id in selectedIds
                            val isVideo = item.mediaType == MediaType.VIDEO

                            Box(
                                modifier = Modifier
                                    .aspectRatio(9f / 13f)
                                    .background(Color(0xFF0E0E10))
                                    .combinedClickable(
                                        onClick = {
                                            if (inSelectionMode) {
                                                selectedIds = if (isSelected) selectedIds - item.id
                                                else selectedIds + item.id
                                            } else {
                                                onOpenItem(item)
                                            }
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = selectedIds + item.id
                                        }
                                    )
                            ) {
                                val previewPath = item.thumbPath.ifBlank { item.localVideoPath }
                                if (previewPath.isNotEmpty() && File(previewPath).exists()) {
                                    AsyncImage(
                                        model = File(previewPath),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .border(2.dp, Color.White.copy(alpha = 0.90f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .background(VaultColors.TextPrimary, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = VaultColors.PitchBlack,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                } else if (item.savedToGallery) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(18.dp)
                                            .background(Color.Black.copy(alpha = 0.58f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = VaultColors.SavedCheck,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }

                                if (showBadges) {
                                    if (isVideo) {
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(5.dp))
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            if (item.durationMs > 0L) {
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Text(
                                                    text = FormatUtils.formatDuration(item.durationMs),
                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(5.dp))
                                                .padding(horizontal = 5.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (item.isCarousel) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Collections,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = "${item.slideCount}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                                    color = Color.White
                                                )
                                            } else {
                                                Text(
                                                    text = "IMG",
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        letterSpacing = 0.4.sp
                                                    ),
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Multi-select batch action bar positioned above floating dock
        AnimatedVisibility(
            visible = inSelectionMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 92.dp, start = 24.dp, end = 24.dp)
        ) {
            LiquidGlassSurface(
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = config.specularBorderColor
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BatchActionChip(
                        icon = Icons.Rounded.Download,
                        label = "Save",
                        onClick = {
                            if (category == VaultCategory.NSFW) {
                                showBatchExportConfirm = true
                            } else {
                                onBatchSaveToGallery(selectedItems)
                                selectedIds = emptySet()
                            }
                        }
                    )
                    BatchActionChip(
                        icon = Icons.Rounded.SwapHoriz,
                        label = "Move",
                        onClick = {
                            onBatchMoveCategory(selectedItems)
                            selectedIds = emptySet()
                        }
                    )
                    BatchActionChip(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Delete",
                        tint = VaultColors.SubtleDanger,
                        onClick = { showBatchDeleteConfirm = true }
                    )
                }
            }
        }
    }

    if (showBatchExportConfirm) {
        GlassConfirmDialog(
            title = "Export ${selectedItems.size} private items?",
            message = "Original untouched files will be copied to public Movies/ReelVault or Pictures/ReelVault.",
            confirmLabel = "Export",
            onCancel = { showBatchExportConfirm = false },
            onConfirm = {
                showBatchExportConfirm = false
                onBatchSaveToGallery(selectedItems)
                selectedIds = emptySet()
            }
        )
    }

    if (showBatchDeleteConfirm) {
        GlassConfirmDialog(
            title = "Delete ${selectedItems.size} items?",
            message = "This permanently removes them from your offline vault.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { showBatchDeleteConfirm = false },
            onConfirm = {
                showBatchDeleteConfirm = false
                onBatchDelete(selectedItems)
                selectedIds = emptySet()
            }
        )
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val config = LocalGlassConfig.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
            .border(
                width = 1.dp,
                color = if (selected) config.specularBorderColor else config.defaultBorderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) VaultColors.TextPrimary else VaultColors.TextSecondary
        )
    }
}

@Composable
private fun BatchActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = VaultColors.TextPrimary,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = tint
        )
    }
}
