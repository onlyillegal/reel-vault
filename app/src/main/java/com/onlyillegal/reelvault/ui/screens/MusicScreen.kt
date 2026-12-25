package com.onlyillegal.reelvault.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors
import java.io.File
import java.text.DateFormat
import java.util.Date

private val MusicAccent = Color(0xFF1DB954)
private val MusicSurfaceCard = Color(0xFF121214)

private enum class MusicFilterPill(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    RECENT("Recent"),
    YOUTUBE("YouTube"),
    INSTAGRAM("Instagram"),
    REDDIT("Reddit")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MusicScreen(
    tracks: List<ReelEntity>,
    currentTrack: ReelEntity?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (queue: List<ReelEntity>, index: Int) -> Unit,
    onShufflePlay: (queue: List<ReelEntity>) -> Unit,
    onDeleteTrack: (ReelEntity) -> Unit,
    onCopyLink: (String) -> Unit,
    onToggleFavorite: (ReelEntity) -> Unit = {}
) {
    val config = LocalGlassConfig.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current

    var activePill by remember { mutableStateOf(MusicFilterPill.ALL) }
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var menuTrack by remember { mutableStateOf<ReelEntity?>(null) }
    var infoTrack by remember { mutableStateOf<ReelEntity?>(null) }
    var deleteConfirmTrack by remember { mutableStateOf<ReelEntity?>(null) }

    val filteredTracks = remember(tracks, activePill, searchQuery) {
        val byPill = when (activePill) {
            MusicFilterPill.ALL -> tracks
            MusicFilterPill.FAVORITES -> tracks.filter { it.isFavorite }
            MusicFilterPill.RECENT -> tracks.sortedByDescending { it.createdAt }.take(25)
            MusicFilterPill.YOUTUBE -> tracks.filter {
                it.platform.equals("YouTube", true) ||
                    it.sourceUrl.contains("youtube.com", true) ||
                    it.sourceUrl.contains("youtu.be", true)
            }
            MusicFilterPill.INSTAGRAM -> tracks.filter {
                it.platform.equals("Instagram", true) ||
                    it.sourceUrl.contains("instagram.com", true) ||
                    it.sourceUrl.contains("instagr.am", true)
            }
            MusicFilterPill.REDDIT -> tracks.filter {
                it.platform.equals("Reddit", true) ||
                    it.sourceUrl.contains("reddit.com", true) ||
                    it.sourceUrl.contains("redd.it", true)
            }
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            byPill
        } else {
            byPill.filter {
                it.title.lowercase().contains(q) ||
                    it.platform.lowercase().contains(q) ||
                    it.sourceUrl.lowercase().contains(q)
            }
        }
    }

    val gridPages = remember(filteredTracks) { filteredTracks.chunked(9) }
    val bottomContentPadding = if (hasMiniPlayer) 168.dp else 104.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(config.canvasColor)
            .statusBarsPadding()
    ) {
        // Header: Title + Search toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Music",
                    style = MaterialTheme.typography.headlineLarge,
                    color = VaultColors.TextPrimary
                )
                Text(
                    text = if (filteredTracks.size == 1) "1 track" else "${filteredTracks.size} tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultColors.TextSecondary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (filteredTracks.isNotEmpty()) {
                    IconButton(onClick = { onShufflePlay(filteredTracks) }) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle Play",
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) searchQuery = ""
                    }
                ) {
                    Icon(
                        imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (searchExpanded) "Close search" else "Search",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }

        // Collapsible Search Bar
        AnimatedVisibility(visible = searchExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF141416))
                    .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = VaultColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search tracks, platforms…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = VaultColors.TextTertiary
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = VaultColors.TextPrimary,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(MusicAccent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = VaultColors.TextSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { searchQuery = "" }
                        )
                    }
                }
            }
        }

        // Scrollable top filter pills: All · Favorites · Recent · YouTube · Instagram · Reddit
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MusicFilterPill.entries.forEach { pill ->
                val selected = activePill == pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) VaultColors.TextPrimary else Color.White.copy(alpha = 0.08f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) Color.Transparent else config.defaultBorderColor,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { activePill = pill }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = pill.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) VaultColors.PitchBlack else VaultColors.TextPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (filteredTracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = VaultColors.TextTertiary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = when {
                            tracks.isEmpty() -> "No music saved yet"
                            activePill == MusicFilterPill.FAVORITES -> "No favorite tracks yet"
                            else -> "No matching tracks"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary
                    )
                    Text(
                        text = when {
                            tracks.isEmpty() -> "Paste or share a link to Music to extract audio"
                            activePill == MusicFilterPill.FAVORITES -> "Mark songs as Favorite from the ⋮ menu"
                            else -> "Try another filter or search query"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary
                    )
                }
            }
        } else {
            val gridPagerState = rememberPagerState(
                pageCount = { gridPages.size.coerceAtLeast(1) }
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                // Swipeable 3x3 rounded cover-art grid with bottom scrim title overlay + dot indicators
                item(key = "ytm_cover_grid") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HorizontalPager(
                            state = gridPagerState,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            pageSpacing = 12.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) { pageIdx ->
                            val pageTracks = gridPages.getOrNull(pageIdx).orEmpty()
                            val baseIndex = pageIdx * 9
                            val rows = pageTracks.chunked(3)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rows.forEachIndexed { rowIdx, rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEachIndexed { colIdx, track ->
                                            val globalIdx = baseIndex + rowIdx * 3 + colIdx
                                            val isCurrent = currentTrack?.id == track.id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MusicSurfaceCard)
                                                    .border(
                                                        width = if (isCurrent) 1.5.dp else 0.5.dp,
                                                        color = if (isCurrent) MusicAccent else Color.White.copy(alpha = 0.08f),
                                                        shape = RoundedCornerShape(10.dp)
                                                    )
                                                    .combinedClickable(
                                                        onClick = { onPlayTrack(filteredTracks, globalIdx) },
                                                        onLongClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            menuTrack = track
                                                        }
                                                    )
                                            ) {
                                                MusicCoverArt(
                                                    thumbPath = track.thumbPath,
                                                    size = null,
                                                    cornerRadius = 10.dp,
                                                    fallbackIconSize = 30.dp,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .fillMaxWidth()
                                                        .height(48.dp)
                                                        .background(
                                                            Brush.verticalGradient(
                                                                colors = listOf(
                                                                    Color.Transparent,
                                                                    Color.Black.copy(alpha = 0.84f)
                                                                )
                                                            )
                                                        )
                                                )
                                                if (isCurrent) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(5.dp)
                                                            .size(20.dp)
                                                            .background(Color.Black.copy(alpha = 0.72f), CircleShape),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                                            contentDescription = null,
                                                            tint = MusicAccent,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = track.title,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 11.sp,
                                                        lineHeight = 13.sp,
                                                        fontWeight = FontWeight.Medium
                                                    ),
                                                    color = if (isCurrent) MusicAccent else Color.White,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(horizontal = 6.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        if (gridPages.size > 1) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val dotCount = gridPages.size.coerceAtMost(8)
                                val activeDot = gridPagerState.currentPage.coerceIn(0, dotCount - 1)
                                repeat(dotCount) { idx ->
                                    Box(
                                        modifier = Modifier
                                            .size(if (idx == activeDot) 7.dp else 5.dp)
                                            .background(
                                                if (idx == activeDot) MusicAccent else Color.White.copy(alpha = 0.28f),
                                                CircleShape
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                // Section header with "Play all" pill
                item(key = "ytm_songs_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = if (activePill == MusicFilterPill.ALL) "Quick picks & songs" else activePill.label,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = VaultColors.TextPrimary
                            )
                            Text(
                                text = if (filteredTracks.size == 1) "1 song" else "${filteredTracks.size} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = VaultColors.TextSecondary
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MusicAccent)
                                .clickable { onPlayTrack(filteredTracks, 0) }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play all",
                                tint = Color.Black,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "Play all",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.Black
                            )
                        }
                    }
                }

                // Compact song rows with overflow menu
                itemsIndexed(filteredTracks, key = { _, item -> item.id }) { index, track ->
                    val isCurrent = currentTrack?.id == track.id
                    MusicTrackRow(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlayTrack(filteredTracks, index) },
                        onMenuClick = { menuTrack = track }
                    )
                }
            }
        }
    }

    // Track Action Sheet (Info, Favorite, Copy Link, Delete)
    menuTrack?.let { track ->
        ModalBottomSheet(
            onDismissRequest = { menuTrack = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MusicCoverArt(
                        thumbPath = track.thumbPath,
                        size = 48.dp,
                        cornerRadius = 8.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = VaultColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildTrackSubtitle(track),
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider(color = VaultColors.GlassBorder)
                SheetActionRow(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    tint = VaultColors.TextPrimary,
                    onClick = {
                        menuTrack = null
                        infoTrack = track
                    }
                )
                SheetActionRow(
                    icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (track.isFavorite) "Remove Favorite" else "Favorite",
                    tint = if (track.isFavorite) VaultColors.FavoriteHeart else VaultColors.TextPrimary,
                    onClick = {
                        menuTrack = null
                        onToggleFavorite(track)
                    }
                )
                SheetActionRow(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy Link",
                    tint = VaultColors.TextPrimary,
                    onClick = {
                        clipboard.setText(AnnotatedString(track.sourceUrl))
                        menuTrack = null
                        onCopyLink("Link copied")
                    }
                )
                SheetActionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = VaultColors.SubtleDanger,
                    onClick = {
                        menuTrack = null
                        deleteConfirmTrack = track
                    }
                )
            }
        }
    }

    // Track Info Sheet
    infoTrack?.let { track ->
        ModalBottomSheet(
            onDismissRequest = { infoTrack = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary
        ) {
            val savedDate = remember(track.createdAt) {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(track.createdAt))
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Track Info",
                    style = MaterialTheme.typography.headlineSmall,
                    color = VaultColors.TextPrimary
                )
                TrackInfoLine("Title", track.title)
                TrackInfoLine("Platform", track.platform)
                TrackInfoLine("Duration", FormatUtils.formatDuration(track.durationMs))
                TrackInfoLine("Size", FormatUtils.formatBytes(track.fileSizeBytes))
                TrackInfoLine("Saved", savedDate)
                TrackInfoLine("Source", track.sourceUrl)
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    deleteConfirmTrack?.let { track ->
        GlassConfirmDialog(
            title = "Delete track?",
            message = "\"${track.title}\" will be permanently removed from Music.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { deleteConfirmTrack = null },
            onConfirm = {
                deleteConfirmTrack = null
                onDeleteTrack(track)
            }
        )
    }
}

@Composable
private fun MusicTrackRow(
    track: ReelEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMenuClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MusicCoverArt(
            thumbPath = track.thumbPath,
            size = 52.dp,
            cornerRadius = 8.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) MusicAccent else VaultColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MusicAccent,
                        modifier = Modifier
                            .size(14.dp)
                            .padding(end = 4.dp)
                    )
                }
                Text(
                    text = buildTrackSubtitle(track),
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onMenuClick) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Track options",
                tint = VaultColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MusicMiniPlayerBar(
    track: ReelEntity,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalGlassConfig.current
    val effectiveDuration = if (durationMs > 0L) durationMs else track.durationMs
    val progress = if (effectiveDuration > 0L) {
        (positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clickable(onClick = onOpenNowPlaying),
        shape = RoundedCornerShape(16.dp),
        fillColor = Color(0xEC161618),
        borderColor = config.specularBorderColor,
        specularAlpha = 0.08f
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Thin top progress line
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(MusicAccent)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MusicCoverArt(
                    thumbPath = track.thumbPath,
                    size = 42.dp,
                    cornerRadius = 8.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = VaultColors.TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    Text(
                        text = track.platform,
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(
    track: ReelEntity,
    queue: List<ReelEntity>,
    currentIndex: Int,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onJumpToIndex: (Int) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var showQueueSheet by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val effectiveDuration = if (durationMs > 0L) durationMs else track.durationMs.coerceAtLeast(1L)
    val liveFraction = (positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
    val sliderValue = if (isDragging) dragFraction else liveFraction
    val displayedPositionMs = if (isDragging) (dragFraction * effectiveDuration).toLong() else positionMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF142419),
                        Color(0xFF0A0C0B),
                        VaultColors.PitchBlack
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Collapse",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = "NOW PLAYING",
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary,
                    letterSpacing = 1.4.sp
                )
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.QueueMusic,
                        contentDescription = "Up Next",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Large centered square cover art
            MusicCoverArt(
                thumbPath = track.thumbPath,
                size = null,
                cornerRadius = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .aspectRatio(1f)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            )

            Spacer(modifier = Modifier.weight(1f))

            // Track title & subtitle
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = VaultColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = track.platform,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VaultColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Interactive seekbar with elapsed / total timestamps
            Slider(
                value = sliderValue,
                onValueChange = { value ->
                    isDragging = true
                    dragFraction = value
                },
                onValueChangeFinished = {
                    val targetMs = (dragFraction * effectiveDuration).toLong()
                    isDragging = false
                    onSeekTo(targetMs)
                },
                colors = SliderDefaults.colors(
                    thumbColor = VaultColors.TextPrimary,
                    activeTrackColor = MusicAccent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = FormatUtils.formatDuration(displayedPositionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary
                )
                Text(
                    text = FormatUtils.formatDuration(if (durationMs > 0L) durationMs else track.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultColors.TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Transport row: Shuffle · Previous · Play/Pause · Next · Repeat
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (shuffleEnabled) MusicAccent else VaultColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(VaultColors.TextPrimary)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = VaultColors.PitchBlack,
                        modifier = Modifier.size(38.dp)
                    )
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(onClick = onCycleRepeat) {
                    val isRepeatActive = repeatMode != Player.REPEAT_MODE_OFF
                    Icon(
                        imageVector = if (repeatMode == Player.REPEAT_MODE_ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                        contentDescription = when (repeatMode) {
                            Player.REPEAT_MODE_ALL -> "Repeat All"
                            Player.REPEAT_MODE_ONE -> "Repeat One"
                            else -> "Repeat Off"
                        },
                        tint = if (isRepeatActive) MusicAccent else VaultColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }
    }

    // Toggleable Up Next queue sheet
    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Up Next",
                        style = MaterialTheme.typography.headlineSmall,
                        color = VaultColors.TextPrimary
                    )
                    Text(
                        text = if (queue.size == 1) "1 track" else "${queue.size} tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.TextSecondary
                    )
                }
                HorizontalDivider(color = VaultColors.GlassBorder)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    itemsIndexed(queue, key = { idx, item -> "${idx}_${item.id}" }) { idx, item ->
                        val active = idx == currentIndex || item.id == track.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onJumpToIndex(idx)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MusicCoverArt(
                                thumbPath = item.thumbPath,
                                size = 44.dp,
                                cornerRadius = 6.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) MusicAccent else VaultColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildTrackSubtitle(item),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MusicAccent,
                                    modifier = Modifier.size(18.dp)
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
private fun MusicCoverArt(
    thumbPath: String,
    size: Dp?,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    fallbackIconSize: Dp = 72.dp
) {
    val file = remember(thumbPath) {
        thumbPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }
    val sizedModifier = if (size != null) modifier.size(size) else modifier
    Box(
        modifier = sizedModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(MusicSurfaceCard),
        contentAlignment = Alignment.Center
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = VaultColors.TextTertiary,
                modifier = Modifier.size(if (size != null) size * 0.45f else fallbackIconSize)
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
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
            color = tint
        )
    }
}

@Composable
private fun TrackInfoLine(label: String, value: String) {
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
            color = VaultColors.TextPrimary
        )
    }
}

private fun buildTrackSubtitle(track: ReelEntity): String {
    return if (track.durationMs > 0L) {
        "${track.platform} · ${FormatUtils.formatDuration(track.durationMs)}"
    } else {
        track.platform
    }
}
