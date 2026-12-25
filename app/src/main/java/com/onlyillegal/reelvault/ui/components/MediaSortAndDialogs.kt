package com.onlyillegal.reelvault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onlyillegal.reelvault.data.db.PlaylistEntity
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.ui.theme.VaultColors

enum class MediaSortOption(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    LONGEST("Longest"),
    SHORTEST("Shortest"),
    LARGEST("Largest File")
}

fun sortMediaItems(items: List<ReelEntity>, sort: MediaSortOption): List<ReelEntity> = when (sort) {
    MediaSortOption.NEWEST -> items.sortedByDescending { it.createdAt }
    MediaSortOption.OLDEST -> items.sortedBy { it.createdAt }
    MediaSortOption.LONGEST -> items.sortedByDescending { it.durationMs }
    MediaSortOption.SHORTEST -> items.sortedWith(
        compareBy<ReelEntity> { if (it.durationMs <= 0L) Long.MAX_VALUE else it.durationMs }
            .thenByDescending { it.createdAt }
    )
    MediaSortOption.LARGEST -> items.sortedByDescending { it.fileSizeBytes }
}

@Composable
fun SortDropdownChip(
    selected: MediaSortOption,
    onSelect: (MediaSortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalGlassConfig.current
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                .clickable { expanded = true }
                .padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Sort,
                contentDescription = "Sort",
                tint = VaultColors.TextSecondary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = selected.label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = VaultColors.TextPrimary
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = VaultColors.TextSecondary,
                modifier = Modifier.size(13.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = VaultColors.ElevatedSheet
        ) {
            MediaSortOption.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (option == selected) VaultColors.SavedCheck else VaultColors.TextPrimary
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
fun TagChipsRow(tags: String, modifier: Modifier = Modifier) {
    val list = remember(tags) {
        tags.split(',').map { it.trim() }.filter { it.isNotBlank() }
    }
    if (list.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Tags",
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextTertiary
        )
        Spacer(modifier = Modifier.height(5.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            list.forEach { tag ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(1.dp, VaultColors.GlassBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "#$tag",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = VaultColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun RenameAndTagsDialog(
    initialTitle: String,
    initialTags: String,
    onDismiss: () -> Unit,
    onSave: (title: String, tags: String) -> Unit
) {
    var titleText by remember(initialTitle) { mutableStateOf(initialTitle) }
    var tagsText by remember(initialTags) { mutableStateOf(initialTags) }
    val config = LocalGlassConfig.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = config.specularBorderColor,
                specularAlpha = 0.10f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Rename & Tags",
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary
                    )

                    GlassTextInput(
                        label = "Title",
                        value = titleText,
                        placeholder = "Display title",
                        onValueChange = { titleText = it }
                    )

                    GlassTextInput(
                        label = "Tags (comma-separated)",
                        value = tagsText,
                        placeholder = "chill, workout, fav",
                        onValueChange = { tagsText = it }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DialogActionButton(
                            label = "Cancel",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        DialogActionButton(
                            label = "Save",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val normalizedTags = tagsText.split(',')
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .distinctBy { it.lowercase() }
                                    .joinToString(", ")
                                onSave(titleText.trim().ifBlank { initialTitle }, normalizedTags)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CreateOrRenamePlaylistDialog(
    title: String,
    initialName: String = "",
    confirmLabel: String = "Create",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val config = LocalGlassConfig.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = config.specularBorderColor,
                specularAlpha = 0.10f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary
                    )
                    GlassTextInput(
                        label = "Playlist name",
                        value = name,
                        placeholder = "e.g. Favorites, Late Night",
                        onValueChange = { name = it }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DialogActionButton(
                            label = "Cancel",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        DialogActionButton(
                            label = confirmLabel,
                            primary = true,
                            enabled = name.trim().isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            onClick = { onConfirm(name.trim()) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    playlists: List<PlaylistEntity>,
    itemCount: Int,
    onDismiss: () -> Unit,
    onSelectPlaylist: (PlaylistEntity) -> Unit,
    onRequestCreateNew: () -> Unit
) {
    val config = LocalGlassConfig.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VaultColors.ElevatedSheet,
        contentColor = VaultColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = if (itemCount == 1) "Add to playlist" else "Add $itemCount items to playlist",
                style = MaterialTheme.typography.titleMedium,
                color = VaultColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
            HorizontalDivider(color = config.defaultBorderColor)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRequestCreateNew)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = VaultColors.SavedCheck,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "New playlist",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = VaultColors.SavedCheck
                )
            }

            if (playlists.isEmpty()) {
                Text(
                    text = "No playlists yet in this tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultColors.TextTertiary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((playlists.size * 52).coerceAtMost(280).dp)
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(pl) }
                                .padding(horizontal = 20.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = VaultColors.TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = VaultColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassTextInput(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    val config = LocalGlassConfig.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = VaultColors.TextSecondary
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF141417))
                .border(1.dp, config.defaultBorderColor, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VaultColors.TextTertiary
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = VaultColors.TextPrimary),
                cursorBrush = SolidColor(VaultColors.TextPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun DialogActionButton(
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    primary && enabled -> Color(0xE6FFFFFF)
                    primary -> Color.White.copy(alpha = 0.25f)
                    else -> VaultColors.GlassFillSubtle
                }
            )
            .border(
                width = 1.dp,
                color = if (primary) Color.Transparent else VaultColors.GlassBorder,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) VaultColors.PitchBlack else VaultColors.TextSecondary
        )
    }
}
