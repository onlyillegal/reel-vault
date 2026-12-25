package com.onlyillegal.reelvault.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SmartDisplay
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.MediaFilter
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.PlaylistEntity
import com.onlyillegal.reelvault.data.db.PlaylistItemCrossRef
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.share.SharePackCodec
import com.onlyillegal.reelvault.ui.components.AddToPlaylistSheet
import com.onlyillegal.reelvault.ui.components.CreateOrRenamePlaylistDialog
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.components.MediaSortOption
import com.onlyillegal.reelvault.ui.components.RenameAndTagsDialog
import com.onlyillegal.reelvault.ui.components.SortDropdownChip
import com.onlyillegal.reelvault.ui.components.TagChipsRow
import com.onlyillegal.reelvault.ui.components.sortMediaItems
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PlatformFilter(val label: String) {
    ALL("All"),
    IG("IG"),
    REDDIT("Reddit"),
    YT("YT")
}

private sealed interface HomeFeedEntry {
    val key: String

    data class LongVideo(val reel: ReelEntity) : HomeFeedEntry {
        override val key: String = "video_${reel.id}"
    }

    data class ShortsShelf(val index: Int, val items: List<ReelEntity>) : HomeFeedEntry {
        override val key: String = "shorts_shelf_${index}_${items.firstOrNull()?.id.orEmpty()}"
    }

    data class PhotoCard(val reel: ReelEntity) : HomeFeedEntry {
        override val key: String = "photo_${reel.id}"
    }
}

/**
 * YouTube-style Vault Home & per-vault section browser:
 * - Isolated strictly inside the active vault (SFW or unlocked Private; no Music mixed in)
 * - Filter chips: All · Shorts · Videos · Photos (synced with HorizontalPager)
 * - Compact search bar, platform filter chips (All / IG / Reddit / YT), and Favorites toggle
 * - All tab: interleaved full-width 16:9 long videos, 2x2 Shorts shelves, and swipeable Photo/Carousel cards
 * - Shorts & Photos tabs: clean bottom-anchored grids with multi-select support
 * - Videos tab: full-width 16:9 horizontal video cards opening VideoWatchScreen
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun VaultGridScreen(
    category: VaultCategory,
    allItems: List<ReelEntity>,
    columns: Int,
    showBadges: Boolean,
    activeFilter: MediaFilter,
    onFilterChange: (MediaFilter) -> Unit,
    onOpenShort: (ReelEntity) -> Unit,
    onOpenLongVideo: (ReelEntity) -> Unit,
    onOpenPhoto: (ReelEntity) -> Unit,
    onToggleFavorite: (ReelEntity) -> Unit,
    onSaveToGallery: (ReelEntity) -> Unit,
    onMoveCategory: (ReelEntity) -> Unit,
    onDelete: (ReelEntity) -> Unit,
    onCopyLink: (String) -> Unit,
    onBatchSaveToGallery: (List<ReelEntity>) -> Unit,
    onBatchMoveCategory: (List<ReelEntity>) -> Unit,
    onBatchDelete: (List<ReelEntity>) -> Unit,
    playlists: List<PlaylistEntity> = emptyList(),
    playlistCrossRefs: List<PlaylistItemCrossRef> = emptyList(),
    onCreatePlaylist: (name: String) -> Unit = {},
    onRenamePlaylist: (playlistId: String, newName: String) -> Unit = { _, _ -> },
    onDeletePlaylist: (playlistId: String) -> Unit = {},
    onAddToPlaylist: (playlistId: String, reelIds: List<String>) -> Unit = { _, _ -> },
    onRenameAndTags: (id: String, title: String, tags: String) -> Unit = { _, _, _ -> },
    onLoadMore: () -> Unit = {},
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val config = LocalGlassConfig.current
    val haptics = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val filters = remember {
        listOf(MediaFilter.ALL, MediaFilter.SHORTS, MediaFilter.VIDEOS, MediaFilter.PHOTOS)
    }
    val initialPage = filters.indexOf(activeFilter).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { filters.size })

    var searchQuery by remember { mutableStateOf("") }
    var platformFilter by remember { mutableStateOf(PlatformFilter.ALL) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(MediaSortOption.NEWEST) }
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistMenuTarget by remember { mutableStateOf<PlaylistEntity?>(null) }
    var playlistToRename by remember { mutableStateOf<PlaylistEntity?>(null) }
    var playlistToDelete by remember { mutableStateOf<PlaylistEntity?>(null) }
    var addToPlaylistIds by remember { mutableStateOf<List<String>?>(null) }
    var renameTagsReel by remember { mutableStateOf<ReelEntity?>(null) }

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showBatchExportConfirm by remember { mutableStateOf(false) }

    var menuReel by remember { mutableStateOf<ReelEntity?>(null) }
    var infoReel by remember { mutableStateOf<ReelEntity?>(null) }
    var deleteConfirmReel by remember { mutableStateOf<ReelEntity?>(null) }
    var exportConfirmReel by remember { mutableStateOf<ReelEntity?>(null) }

    LaunchedEffect(playlists) {
        if (selectedPlaylistId != null && playlists.none { it.id == selectedPlaylistId }) {
            selectedPlaylistId = null
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        val currentFilter = filters.getOrElse(pagerState.currentPage) { MediaFilter.ALL }
        if (currentFilter != activeFilter) {
            onFilterChange(currentFilter)
        }
    }

    val selectedPlaylistReelIds = remember(selectedPlaylistId, playlistCrossRefs) {
        if (selectedPlaylistId == null) null
        else playlistCrossRefs.filter { it.playlistId == selectedPlaylistId }.map { it.reelId }.toSet()
    }

    // Filter strictly within this vault (exclude any Audio/Music items), include tags & playlist filter, and apply sort
    val scopedItems = remember(allItems, searchQuery, platformFilter, favoritesOnly, selectedPlaylistReelIds, sortOption) {
        val q = searchQuery.trim()
        val filtered = allItems.filter { item ->
            if (item.mediaType == MediaType.AUDIO) return@filter false
            if (selectedPlaylistReelIds != null && item.id !in selectedPlaylistReelIds) return@filter false
            if (favoritesOnly && !item.isFavorite) return@filter false
            val matchesPlatform = when (platformFilter) {
                PlatformFilter.ALL -> true
                PlatformFilter.IG -> item.platform.equals("Instagram", true) ||
                    item.sourceUrl.contains("instagram.com", true) ||
                    item.sourceUrl.contains("instagr.am", true)
                PlatformFilter.REDDIT -> item.platform.equals("Reddit", true) ||
                    item.sourceUrl.contains("reddit.com", true) ||
                    item.sourceUrl.contains("redd.it", true) ||
                    item.sourceUrl.contains("redgifs.com", true)
                PlatformFilter.YT -> item.platform.equals("YouTube", true) ||
                    item.sourceUrl.contains("youtube.com", true) ||
                    item.sourceUrl.contains("youtu.be", true)
            }
            if (!matchesPlatform) return@filter false
            if (q.isEmpty()) true else {
                item.title.contains(q, ignoreCase = true) ||
                    item.platform.contains(q, ignoreCase = true) ||
                    item.sourceUrl.contains(q, ignoreCase = true) ||
                    item.tags.contains(q, ignoreCase = true)
            }
        }
        sortMediaItems(filtered, sortOption)
    }

    val shortsOnly = remember(scopedItems) {
        scopedItems.filter { it.isShortVideo || (it.isRedditItem && it.mediaType == MediaType.PHOTO) }
    }
    val videosOnly = remember(scopedItems) { scopedItems.filter { it.isLongVideo } }
    val photosOnly = remember(scopedItems) { scopedItems.filter { it.mediaType == MediaType.PHOTO } }
    val mixedShortsAndPhotos = remember(scopedItems) {
        scopedItems.filter { it.isShortVideo || it.mediaType == MediaType.PHOTO }
    }

    val homeFeedEntries = remember(videosOnly, mixedShortsAndPhotos) {
        buildHomeFeedEntries(
            longVideos = videosOnly,
            shortsAndPhotos = mixedShortsAndPhotos
        )
    }

    val currentPageCount = when (filters.getOrElse(pagerState.currentPage) { MediaFilter.ALL }) {
        MediaFilter.ALL -> scopedItems.size
        MediaFilter.SHORTS -> shortsOnly.size
        MediaFilter.VIDEOS -> videosOnly.size
        MediaFilter.PHOTOS -> photosOnly.size
    }

    val inSelectionMode = selectedIds.isNotEmpty()
    val exportDialogOpen = showBatchExportConfirm || exportConfirmReel != null

    LaunchedEffect(exportDialogOpen) {
        onNsfwExportConfirmChange(exportDialogOpen)
    }

    val selectedItems = remember(selectedIds, scopedItems) {
        scopedItems.filter { it.id in selectedIds }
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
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
                        text = if (inSelectionMode) {
                            "${selectedIds.size} selected"
                        } else if (category == VaultCategory.NSFW) {
                            "Private · $currentPageCount"
                        } else {
                            "Vault · $currentPageCount"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = VaultColors.TextPrimary
                    )
                }

                if (inSelectionMode) {
                    val activeGridItems = when (filters.getOrElse(pagerState.currentPage) { MediaFilter.ALL }) {
                        MediaFilter.SHORTS -> shortsOnly
                        MediaFilter.VIDEOS -> videosOnly
                        MediaFilter.PHOTOS -> photosOnly
                        MediaFilter.ALL -> scopedItems
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .height(34.dp)
                                .clickable {
                                    selectedIds = if (selectedIds.size == activeGridItems.size) {
                                        emptySet()
                                    } else {
                                        activeGridItems.map { it.id }.toSet()
                                    }
                                },
                            shape = RoundedCornerShape(17.dp),
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Text(
                                text = if (selectedIds.size == activeGridItems.size) "None" else "All",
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

            // Compact Search Bar
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(40.dp),
                shape = RoundedCornerShape(20.dp),
                fillColor = Color(0xFF121215),
                borderColor = config.defaultBorderColor,
                blurRadiusPx = 0f,
                specularAlpha = 0.04f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = VaultColors.TextTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search title, platform, or link...",
                                style = MaterialTheme.typography.bodySmall,
                                color = VaultColors.TextTertiary
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = VaultColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(VaultColors.TextPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { searchQuery = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = VaultColors.TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Primary section chips: All · Shorts · Videos · Photos
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEachIndexed { idx, filter ->
                    val label = when (filter) {
                        MediaFilter.ALL -> "All"
                        MediaFilter.SHORTS -> "Shorts"
                        MediaFilter.VIDEOS -> "Videos"
                        MediaFilter.PHOTOS -> "Photos"
                    }
                    FilterChipPill(
                        label = label,
                        selected = pagerState.currentPage == idx,
                        onClick = { scope.launch { pagerState.animateScrollToPage(idx) } }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Secondary platform chips (All / IG / Reddit / YT) + Favorites toggle pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlatformFilter.entries.forEach { pf ->
                    SmallFilterChipPill(
                        label = pf.label,
                        selected = platformFilter == pf,
                        onClick = { platformFilter = pf }
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (favoritesOnly) VaultColors.FavoriteHeart.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.05f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (favoritesOnly) VaultColors.FavoriteHeart.copy(alpha = 0.65f)
                            else config.defaultBorderColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { favoritesOnly = !favoritesOnly }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (favoritesOnly) Icons.Rounded.Favorite
                            else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorites",
                            tint = if (favoritesOnly) VaultColors.FavoriteHeart else VaultColors.TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Favorites",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (favoritesOnly) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (favoritesOnly) VaultColors.TextPrimary else VaultColors.TextSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(2.dp))
                SortDropdownChip(
                    selected = sortOption,
                    onSelect = { sortOption = it }
                )
            }

            // Custom playlists row (+ Playlist + scoped playlist filter pills; long-press pill to rename/delete)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                        .clickable { showCreatePlaylistDialog = true }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "New playlist",
                        tint = VaultColors.SavedCheck,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Playlist",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = VaultColors.SavedCheck,
                        fontWeight = FontWeight.Medium
                    )
                }

                playlists.forEach { pl ->
                    val selected = selectedPlaylistId == pl.id
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) VaultColors.TextPrimary else Color.White.copy(alpha = 0.05f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) Color.Transparent else config.defaultBorderColor,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .combinedClickable(
                                onClick = {
                                    selectedPlaylistId = if (selected) null else pl.id
                                },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    playlistMenuTarget = pl
                                }
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistPlay,
                            contentDescription = null,
                            tint = if (selected) VaultColors.PitchBlack else VaultColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = pl.name,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) VaultColors.PitchBlack else VaultColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // HorizontalPager strictly inside the active vault (never crosses SFW <-> Private)
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !inSelectionMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val pageFilter = filters.getOrElse(page) { MediaFilter.ALL }
                when (pageFilter) {
                    MediaFilter.ALL -> {
                        if (homeFeedEntries.isEmpty()) {
                            EmptySectionPlaceholder(
                                text = when {
                                    searchQuery.isNotBlank() || platformFilter != PlatformFilter.ALL || favoritesOnly ->
                                        "No matching items"
                                    category == VaultCategory.NSFW -> "No private items"
                                    else -> "Vault is empty"
                                }
                            )
                        } else {
                            val listState = rememberLazyListState()
                            LaunchedEffect(listState, homeFeedEntries.size) {
                                snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                                    .distinctUntilChanged()
                                    .collect { lastVisible ->
                                        if (lastVisible >= homeFeedEntries.size - 3) onLoadMore()
                                    }
                            }
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(top = 4.dp, bottom = 110.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(
                                    items = homeFeedEntries,
                                    key = { it.key }
                                ) { entry ->
                                    when (entry) {
                                        is HomeFeedEntry.LongVideo -> {
                                            val id = entry.reel.id
                                            LongVideoFeedCard(
                                                reel = entry.reel,
                                                showBadges = showBadges,
                                                isSelected = id in selectedIds,
                                                onClick = {
                                                    if (inSelectionMode) {
                                                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                                                    } else {
                                                        onOpenLongVideo(entry.reel)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    selectedIds = selectedIds + id
                                                },
                                                onMenuClick = { menuReel = entry.reel }
                                            )
                                        }
                                        is HomeFeedEntry.ShortsShelf -> {
                                            ShortsShelfBlock(
                                                items = entry.items,
                                                showBadges = showBadges,
                                                selectedIds = selectedIds,
                                                onShortClick = { item ->
                                                    if (inSelectionMode) {
                                                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                                    } else if (item.mediaType == MediaType.PHOTO) {
                                                        onOpenPhoto(item)
                                                    } else {
                                                        onOpenShort(item)
                                                    }
                                                },
                                                onShortLongClick = { item ->
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    selectedIds = selectedIds + item.id
                                                }
                                            )
                                        }
                                        is HomeFeedEntry.PhotoCard -> {
                                            val id = entry.reel.id
                                            PhotoFeedCard(
                                                reel = entry.reel,
                                                showBadges = showBadges,
                                                isSelected = id in selectedIds,
                                                onClick = {
                                                    if (inSelectionMode) {
                                                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                                                    } else {
                                                        onOpenPhoto(entry.reel)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    selectedIds = selectedIds + id
                                                },
                                                onMenuClick = { menuReel = entry.reel }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    MediaFilter.VIDEOS -> {
                        if (videosOnly.isEmpty()) {
                            EmptySectionPlaceholder(
                                text = "No horizontal videos yet"
                            )
                        } else {
                            val listState = rememberLazyListState()
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(top = 4.dp, bottom = 110.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(
                                    items = videosOnly,
                                    key = { "vid_${it.id}" }
                                ) { reel ->
                                    val id = reel.id
                                    LongVideoFeedCard(
                                        reel = reel,
                                        showBadges = showBadges,
                                        isSelected = id in selectedIds,
                                        onClick = {
                                            if (inSelectionMode) {
                                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                                            } else {
                                                onOpenLongVideo(reel)
                                            }
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = selectedIds + id
                                        },
                                        onMenuClick = { menuReel = reel }
                                    )
                                }
                            }
                        }
                    }

                    MediaFilter.SHORTS -> {
                        VaultBottomGrid(
                            items = shortsOnly,
                            emptyText = "No Shorts",
                            columns = columns,
                            showBadges = showBadges,
                            selectedIds = selectedIds,
                            inSelectionMode = inSelectionMode,
                            onToggleSelect = { id ->
                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            },
                            onStartSelect = { id ->
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedIds = selectedIds + id
                            },
                            onOpenItem = onOpenShort,
                            onLoadMore = onLoadMore
                        )
                    }

                    MediaFilter.PHOTOS -> {
                        VaultBottomGrid(
                            items = photosOnly,
                            emptyText = "No photos",
                            columns = columns,
                            showBadges = showBadges,
                            selectedIds = selectedIds,
                            inSelectionMode = inSelectionMode,
                            onToggleSelect = { id ->
                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            },
                            onStartSelect = { id ->
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedIds = selectedIds + id
                            },
                            onOpenItem = onOpenPhoto,
                            onLoadMore = onLoadMore
                        )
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
                        .padding(horizontal = 8.dp, vertical = 10.dp),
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
                        icon = Icons.Rounded.PlaylistAdd,
                        label = "Playlist",
                        onClick = {
                            addToPlaylistIds = selectedItems.map { it.id }
                        }
                    )
                    BatchActionChip(
                        icon = Icons.Rounded.Share,
                        label = "Share Code",
                        onClick = {
                            val code = SharePackCodec.encode(selectedItems)
                            SharePackCodec.copyAndShare(context, code, selectedItems.size)
                            onCopyLink("Pack code copied (${selectedItems.size})")
                            selectedIds = emptySet()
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

    // Per-card three-dot menu sheet (Info, Copy Link, Rename & Tags, Add to playlist, Favorite, Save, Move, Delete)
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
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                HomeSheetItem(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    onClick = {
                        menuReel = null
                        infoReel = reel
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.Edit,
                    label = "Rename & Tags",
                    onClick = {
                        menuReel = null
                        renameTagsReel = reel
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.PlaylistAdd,
                    label = "Add to playlist",
                    onClick = {
                        menuReel = null
                        addToPlaylistIds = listOf(reel.id)
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy Link",
                    onClick = {
                        menuReel = null
                        clipboard.setText(AnnotatedString(reel.sourceUrl))
                        onCopyLink("Link copied")
                    }
                )
                HomeSheetItem(
                    icon = if (reel.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (reel.isFavorite) "Remove Favorite" else "Favorite",
                    tint = if (reel.isFavorite) VaultColors.FavoriteHeart else VaultColors.TextPrimary,
                    onClick = {
                        menuReel = null
                        onToggleFavorite(reel)
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.Download,
                    label = "Save to Gallery",
                    onClick = {
                        menuReel = null
                        if (category == VaultCategory.NSFW) {
                            exportConfirmReel = reel
                        } else {
                            onSaveToGallery(reel)
                        }
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.SwapHoriz,
                    label = if (category == VaultCategory.SFW) "Move to Locked" else "Move to Unlocked",
                    onClick = {
                        menuReel = null
                        onMoveCategory(reel)
                    }
                )
                HorizontalDivider(color = config.defaultBorderColor, modifier = Modifier.padding(vertical = 4.dp))
                HomeSheetItem(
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

    infoReel?.let { reel ->
        val dateStr = remember(reel.createdAt) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(reel.createdAt))
        }
        val resStr = if (reel.width > 0 && reel.height > 0) "${reel.width} × ${reel.height}" else "Unknown"
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { infoReel = null },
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
                    text = if (reel.mediaType == MediaType.VIDEO) "Video Info" else "Photo Info",
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary
                )
                HomeInfoRow("Title", reel.title.ifBlank { "Untitled" })
                HomeInfoRow("Platform", reel.platform)
                HomeInfoRow("Source URL", reel.sourceUrl)
                HomeInfoRow("File Size", FormatUtils.formatBytes(reel.fileSizeBytes))
                HomeInfoRow("Resolution", resStr)
                HomeInfoRow("Saved", dateStr)
                TagChipsRow(reel.tags)
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    renameTagsReel?.let { reel ->
        RenameAndTagsDialog(
            initialTitle = reel.title,
            initialTags = reel.tags,
            onDismiss = { renameTagsReel = null },
            onSave = { newTitle, newTags ->
                renameTagsReel = null
                onRenameAndTags(reel.id, newTitle, newTags)
            }
        )
    }

    addToPlaylistIds?.let { targetIds ->
        AddToPlaylistSheet(
            playlists = playlists,
            itemCount = targetIds.size,
            onDismiss = { addToPlaylistIds = null },
            onSelectPlaylist = { pl ->
                addToPlaylistIds = null
                onAddToPlaylist(pl.id, targetIds)
                selectedIds = emptySet()
            },
            onRequestCreateNew = {
                addToPlaylistIds = null
                showCreatePlaylistDialog = true
            }
        )
    }

    if (showCreatePlaylistDialog) {
        CreateOrRenamePlaylistDialog(
            title = "New Playlist",
            confirmLabel = "Create",
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name ->
                showCreatePlaylistDialog = false
                onCreatePlaylist(name)
            }
        )
    }

    playlistMenuTarget?.let { pl ->
        ModalBottomSheet(
            onDismissRequest = { playlistMenuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary,
            scrimColor = Color.Black.copy(alpha = 0.6f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = pl.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = VaultColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
                HorizontalDivider(color = config.defaultBorderColor)
                HomeSheetItem(
                    icon = Icons.Rounded.Edit,
                    label = "Rename playlist",
                    onClick = {
                        playlistMenuTarget = null
                        playlistToRename = pl
                    }
                )
                HomeSheetItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete playlist (keeps media)",
                    tint = VaultColors.SubtleDanger,
                    onClick = {
                        playlistMenuTarget = null
                        playlistToDelete = pl
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    playlistToRename?.let { pl ->
        CreateOrRenamePlaylistDialog(
            title = "Rename Playlist",
            initialName = pl.name,
            confirmLabel = "Rename",
            onDismiss = { playlistToRename = null },
            onConfirm = { newName ->
                playlistToRename = null
                onRenamePlaylist(pl.id, newName)
            }
        )
    }

    playlistToDelete?.let { pl ->
        GlassConfirmDialog(
            title = "Delete \"${pl.name}\"?",
            message = "Removes the playlist only. Your saved videos and photos stay untouched.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { playlistToDelete = null },
            onConfirm = {
                playlistToDelete = null
                onDeletePlaylist(pl.id)
            }
        )
    }

    exportConfirmReel?.let { reel ->
        GlassConfirmDialog(
            title = "Export private item?",
            message = "This copies the exact original file into public Movies/ReelVault or Pictures/ReelVault.",
            confirmLabel = "Export",
            onCancel = { exportConfirmReel = null },
            onConfirm = {
                exportConfirmReel = null
                onSaveToGallery(reel)
            }
        )
    }

    deleteConfirmReel?.let { reel ->
        GlassConfirmDialog(
            title = "Delete item?",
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

private fun buildHomeFeedEntries(
    longVideos: List<ReelEntity>,
    shortsAndPhotos: List<ReelEntity>
): List<HomeFeedEntry> {
    val entries = mutableListOf<HomeFeedEntry>()
    var vIdx = 0
    var spIdx = 0
    var shelfCount = 0

    while (vIdx < longVideos.size || spIdx < shortsAndPhotos.size) {
        repeat(if (vIdx == 0) 2 else 1) {
            if (vIdx < longVideos.size) {
                entries.add(HomeFeedEntry.LongVideo(longVideos[vIdx++]))
            }
        }
        if (spIdx < shortsAndPhotos.size) {
            val end = (spIdx + 4).coerceAtMost(shortsAndPhotos.size)
            entries.add(HomeFeedEntry.ShortsShelf(shelfCount++, shortsAndPhotos.subList(spIdx, end)))
            spIdx = end
        }
    }
    return entries
}

@Composable
private fun EmptySectionPlaceholder(text: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = VaultColors.TextSecondary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LongVideoFeedCard(
    reel: ReelEntity,
    showBadges: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: () -> Unit
) {
    val dateLabel = remember(reel.createdAt) { formatShortDate(reel.createdAt) }
    val previewPath = reel.thumbPath.ifBlank { reel.localVideoPath }
    val progress = if (reel.durationMs > 0L && reel.lastPositionMs > 0L) {
        (reel.lastPositionMs.toFloat() / reel.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, Color.White.copy(alpha = 0.90f))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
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
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(24.dp)
                        .background(VaultColors.TextPrimary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = VaultColors.PitchBlack,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            if (showBadges && reel.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = FormatUtils.formatDuration(reel.durationMs),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = Color.White
                    )
                }
            }
            if (progress > 0.02f && progress < 0.98f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .background(VaultColors.SubtleDanger)
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reel.title.ifBlank { "Untitled video" },
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = VaultColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${reel.platform} · $dateLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (reel.isFavorite) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Favorite",
                            tint = VaultColors.FavoriteHeart,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMenuClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Options",
                    tint = VaultColors.TextSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortsShelfBlock(
    items: List<ReelEntity>,
    showBadges: Boolean,
    selectedIds: Set<String>,
    onShortClick: (ReelEntity) -> Unit,
    onShortLongClick: (ReelEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.SmartDisplay,
                contentDescription = null,
                tint = VaultColors.SubtleDanger,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Shorts",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = VaultColors.TextPrimary
            )
        }

        val rows = remember(items) { items.chunked(2) }
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { short ->
                    val previewPath = short.thumbPath.ifBlank { short.localVideoPath }
                    val isSelected = short.id in selectedIds
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(9f / 13f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0E0E10))
                            .then(
                                if (isSelected) {
                                    Modifier.border(2.dp, Color.White.copy(alpha = 0.90f), RoundedCornerShape(12.dp))
                                } else Modifier
                            )
                            .combinedClickable(
                                onClick = { onShortClick(short) },
                                onLongClick = { onShortLongClick(short) }
                            )
                    ) {
                        if (previewPath.isNotEmpty() && File(previewPath).exists()) {
                            AsyncImage(
                                model = File(previewPath),
                                contentDescription = short.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.42f))
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(7.dp)
                                    .size(22.dp)
                                    .background(VaultColors.TextPrimary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = VaultColors.PitchBlack,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(68.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                    )
                                )
                        )
                        if (showBadges) {
                            if (short.mediaType == MediaType.PHOTO) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (short.isCarousel) {
                                        Icon(
                                            imageVector = Icons.Rounded.Collections,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "${short.slideCount}",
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
                            } else if (short.durationMs > 0L) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = FormatUtils.formatDuration(short.durationMs),
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        Text(
                            text = short.title.ifBlank { short.platform },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Medium,
                                lineHeight = 15.sp
                            ),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoFeedCard(
    reel: ReelEntity,
    showBadges: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: () -> Unit
) {
    val slides = remember(reel.id, reel.carouselPaths, reel.localVideoPath) { reel.allMediaPaths() }
    val dateLabel = remember(reel.createdAt) { formatShortDate(reel.createdAt) }
    val cardPagerState = rememberPagerState(pageCount = { slides.size.coerceAtLeast(1) })
    val videoExts = remember { setOf("mp4", "mkv", "webm", "mov", "m4v") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, Color.White.copy(alpha = 0.90f))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .background(Color(0xFF0E0E10))
        ) {
            if (slides.size > 1) {
                HorizontalPager(
                    state = cardPagerState,
                    modifier = Modifier.fillMaxSize()
                ) { idx ->
                    val path = slides[idx]
                    val displayPath = if (File(path).extension.lowercase() in videoExts &&
                        reel.thumbPath.isNotBlank() && File(reel.thumbPath).exists()
                    ) reel.thumbPath else path
                    if (File(displayPath).exists()) {
                        AsyncImage(
                            model = File(displayPath),
                            contentDescription = reel.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            } else {
                val path = slides.firstOrNull().orEmpty()
                if (path.isNotEmpty() && File(path).exists()) {
                    AsyncImage(
                        model = File(path),
                        contentDescription = reel.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .size(24.dp)
                        .background(VaultColors.TextPrimary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = VaultColors.PitchBlack,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (showBadges) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (slides.size > 1) {
                        Icon(
                            imageVector = Icons.Rounded.Collections,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${cardPagerState.currentPage + 1}/${slides.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = "IMG",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                            color = Color.White
                        )
                    }
                }
            }

            if (slides.size > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val dotCount = slides.size.coerceAtMost(8)
                    val activeDot = cardPagerState.currentPage.coerceIn(0, dotCount - 1)
                    repeat(dotCount) { idx ->
                        Box(
                            modifier = Modifier
                                .size(if (idx == activeDot) 6.dp else 5.dp)
                                .background(
                                    if (idx == activeDot) Color.White else Color.White.copy(alpha = 0.42f),
                                    CircleShape
                                )
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reel.title.ifBlank { "${reel.platform} photo" },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = VaultColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${reel.platform} · $dateLabel" +
                        if (slides.size > 1) " · ${slides.size} slides" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMenuClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Options",
                    tint = VaultColors.TextSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultBottomGrid(
    items: List<ReelEntity>,
    emptyText: String,
    columns: Int,
    showBadges: Boolean,
    selectedIds: Set<String>,
    inSelectionMode: Boolean,
    onToggleSelect: (String) -> Unit,
    onStartSelect: (String) -> Unit,
    onOpenItem: (ReelEntity) -> Unit,
    onLoadMore: () -> Unit
) {
    if (items.isEmpty()) {
        EmptySectionPlaceholder(text = emptyText)
        return
    }

    // Bottom-anchored LazyVerticalGrid: newest items (index 0) sit at the bottom
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, items.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (items.isNotEmpty() && lastVisible >= items.size - 4) {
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
            items = items,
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
                            if (inSelectionMode) onToggleSelect(item.id)
                            else onOpenItem(item)
                        },
                        onLongClick = { onStartSelect(item.id) }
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
private fun SmallFilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val config = LocalGlassConfig.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f))
            .border(
                width = 1.dp,
                color = if (selected) config.specularBorderColor else config.defaultBorderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) VaultColors.TextPrimary else VaultColors.TextSecondary
        )
    }
}

@Composable
private fun BatchActionChip(
    icon: ImageVector,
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

@Composable
private fun HomeSheetItem(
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
private fun HomeInfoRow(label: String, value: String) {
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

private fun formatShortDate(timestampMs: Long): String {
    return runCatching {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("")
}
