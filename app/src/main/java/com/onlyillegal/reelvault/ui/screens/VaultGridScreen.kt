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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.theme.VaultColors
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultGridScreen(
    category: VaultCategory,
    reels: List<ReelEntity>,
    onSelectClip: (index: Int) -> Unit,
    onSwitchToFeed: () -> Unit,
    onBatchSaveToGallery: (List<ReelEntity>) -> Unit,
    onBatchMoveCategory: (List<ReelEntity>) -> Unit,
    onBatchDelete: (List<ReelEntity>) -> Unit,
    onNsfwExportConfirmChange: (Boolean) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showBatchExportConfirm by remember { mutableStateOf(false) }

    val inSelectionMode = selectedIds.isNotEmpty()

    LaunchedEffect(showBatchExportConfirm) {
        onNsfwExportConfirmChange(showBatchExportConfirm)
    }

    val selectedReels = remember(selectedIds, reels) {
        reels.filter { it.id in selectedIds }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.PitchBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        text = if (inSelectionMode) "${selectedIds.size} selected" else "${reels.size}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = VaultColors.TextPrimary
                    )
                }

                if (inSelectionMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .height(36.dp)
                                .clickable {
                                    selectedIds = if (selectedIds.size == reels.size) {
                                        emptySet()
                                    } else {
                                        reels.map { it.id }.toSet()
                                    }
                                },
                            shape = RoundedCornerShape(18.dp),
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Text(
                                text = if (selectedIds.size == reels.size) "None" else "All",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        LiquidGlassIconButton(
                            onClick = { selectedIds = emptySet() },
                            size = 36.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    LiquidGlassIconButton(
                        onClick = onSwitchToFeed,
                        size = 38.dp,
                        fillColor = VaultColors.GlassFillSubtle
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Feed View",
                            tint = VaultColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (reels.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (category == VaultCategory.NSFW) "No private clips" else "Vault is empty",
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextSecondary
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(reels, key = { _, item -> item.id }) { index, reel ->
                        val isSelected = reel.id in selectedIds
                        Box(
                            modifier = Modifier
                                .aspectRatio(9f / 14f)
                                .background(Color(0xFF0E0E10))
                                .combinedClickable(
                                    onClick = {
                                        if (inSelectionMode) {
                                            selectedIds = if (isSelected) selectedIds - reel.id
                                            else selectedIds + reel.id
                                        } else {
                                            onSelectClip(index)
                                        }
                                    },
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selectedIds = selectedIds + reel.id
                                    }
                                )
                        ) {
                            if (reel.thumbPath.isNotEmpty() && File(reel.thumbPath).exists()) {
                                AsyncImage(
                                    model = File(reel.thumbPath),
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
                                        .border(2.dp, Color.White.copy(alpha = 0.85f))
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
                            } else if (reel.savedToGallery) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(18.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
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

                            if (reel.durationMs > 0L) {
                                Text(
                                    text = FormatUtils.formatDuration(reel.durationMs),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .background(
                                            Color.Black.copy(alpha = 0.55f),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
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
                .padding(bottom = 92.dp, start = 20.dp, end = 20.dp)
        ) {
            LiquidGlassSurface(
                shape = RoundedCornerShape(24.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = VaultColors.GlassBorderSpecular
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
                                onBatchSaveToGallery(selectedReels)
                                selectedIds = emptySet()
                            }
                        }
                    )
                    BatchActionChip(
                        icon = Icons.Rounded.SwapHoriz,
                        label = "Move",
                        onClick = {
                            onBatchMoveCategory(selectedReels)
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
            title = "Export ${selectedReels.size} private clips?",
            message = "These copies will be visible in public Movies/ReelVault.",
            confirmLabel = "Export",
            onCancel = { showBatchExportConfirm = false },
            onConfirm = {
                showBatchExportConfirm = false
                onBatchSaveToGallery(selectedReels)
                selectedIds = emptySet()
            }
        )
    }

    if (showBatchDeleteConfirm) {
        GlassConfirmDialog(
            title = "Delete ${selectedReels.size} clips?",
            message = "This permanently removes them from your offline vault.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { showBatchDeleteConfirm = false },
            onConfirm = {
                showBatchDeleteConfirm = false
                onBatchDelete(selectedReels)
                selectedIds = emptySet()
            }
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
