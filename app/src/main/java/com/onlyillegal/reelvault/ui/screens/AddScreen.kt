package com.onlyillegal.reelvault.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onlyillegal.reelvault.data.db.DownloadStatus
import com.onlyillegal.reelvault.data.db.DownloadTaskEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import com.onlyillegal.reelvault.data.share.SharePackCodec
import com.onlyillegal.reelvault.data.share.SharePackItem
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors

@Composable
fun AddScreen(
    tasks: List<DownloadTaskEntity>,
    onEnqueue: (url: String, category: VaultCategory) -> Unit,
    onEnqueueGallery: (url: String) -> Unit = {},
    onOpenBrowser: () -> Unit,
    onRetry: (DownloadTaskEntity) -> Unit,
    onDismiss: (DownloadTaskEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onImportPack: (items: List<SharePackItem>, overrideCategory: VaultCategory?) -> Unit = { _, _ -> }
) {
    val config = LocalGlassConfig.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var inputVisible by remember { mutableStateOf(false) }
    var urlText by remember { mutableStateOf("") }
    var requestFocusTick by remember { mutableStateOf(0) }
    var logTask by remember { mutableStateOf<DownloadTaskEntity?>(null) }
    var pendingPackItems by remember { mutableStateOf<List<SharePackItem>?>(null) }

    LaunchedEffect(requestFocusTick) {
        if (requestFocusTick > 0 && inputVisible) {
            runCatching {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        }
    }

    val detectedPackCode = remember(urlText) { SharePackCodec.extractPackCode(urlText) }
    val isUrlValid = UrlUtils.extractFirstUrl(urlText) != null

    fun openPackPreview(rawCode: String): Boolean {
        return SharePackCodec.decode(rawCode).fold(
            onSuccess = { items ->
                pendingPackItems = items
                keyboard?.hide()
                true
            },
            onFailure = { err ->
                onShowMessage(err.message ?: "Invalid pack code")
                false
            }
        )
    }

    fun triggerAddLink() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val clip = clipboard.getText()?.text
        val packCode = SharePackCodec.extractPackCode(clip)
        if (packCode != null) {
            urlText = packCode
            inputVisible = true
            openPackPreview(packCode)
            return
        }
        val foundUrl = UrlUtils.extractFirstUrl(clip)
        if (foundUrl != null) {
            urlText = foundUrl
            inputVisible = true
        } else {
            inputVisible = true
            requestFocusTick++
        }
    }

    fun submitCategory(category: VaultCategory) {
        if (detectedPackCode != null) {
            openPackPreview(detectedPackCode)
            return
        }
        val cleaned = UrlUtils.extractFirstUrl(urlText)
        if (cleaned == null) {
            onShowMessage("Paste a valid link first")
            requestFocusTick++
            return
        }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onEnqueue(cleaned, category)
        urlText = ""
        inputVisible = false
        keyboard?.hide()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(config.canvasColor)
            .statusBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.weight(if (tasks.isEmpty()) 1f else 0.72f))

            // Hero Center Liquid Glass "Add Link" Button
            val heroInteraction = remember { MutableInteractionSource() }
            val heroPressed by heroInteraction.collectIsPressedAsState()
            val heroScale by animateFloatAsState(
                targetValue = if (heroPressed) 0.95f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "heroScale"
            )

            LiquidGlassSurface(
                modifier = Modifier
                    .height(68.dp)
                    .width(230.dp)
                    .graphicsLayer {
                        scaleX = heroScale
                        scaleY = heroScale
                    }
                    .clickable(
                        interactionSource = heroInteraction,
                        indication = null,
                        onClick = ::triggerAddLink
                    ),
                shape = RoundedCornerShape(34.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = config.specularBorderColor,
                borderWidth = 1.dp,
                specularAlpha = 0.14f
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (inputVisible) Icons.Rounded.ContentPaste else Icons.Rounded.Add,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (inputVisible) "Paste Link" else "Add Link",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp
                        ),
                        color = VaultColors.TextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LiquidGlassSurface(
                modifier = Modifier
                    .height(44.dp)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenBrowser()
                    },
                shape = RoundedCornerShape(22.dp),
                fillColor = VaultColors.GlassFillSubtle,
                borderColor = config.defaultBorderColor,
                borderWidth = 1.dp,
                specularAlpha = 0.08f
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = VaultColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Browse & Grab",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium
                        ),
                        color = VaultColors.TextPrimary
                    )
                }
            }

            // Sleek Liquid Glass URL Input Bar + 1-Tap Category Buttons
            AnimatedVisibility(
                visible = inputVisible,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(27.dp),
                        fillColor = VaultColors.GlassFill,
                        borderColor = if (isUrlValid) config.specularBorderColor else config.defaultBorderColor
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (urlText.isEmpty()) {
                                    Text(
                                        text = "https://...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = VaultColors.TextTertiary
                                    )
                                }
                                BasicTextField(
                                    value = urlText,
                                    onValueChange = { urlText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = VaultColors.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(VaultColors.TextPrimary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = { keyboard?.hide() }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                )
                            }

                            if (urlText.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clickable { urlText = "" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = VaultColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clickable {
                                            clipboard.getText()?.text?.let { urlText = it.trim() }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = "Paste",
                                        tint = VaultColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val extractedPreviewUrl = UrlUtils.extractFirstUrl(urlText)
                    if (detectedPackCode != null) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clickable { openPackPreview(detectedPackCode) },
                            shape = RoundedCornerShape(14.dp),
                            fillColor = VaultColors.GlassFillStrong,
                            borderColor = config.specularBorderColor
                        ) {
                            Text(
                                text = "RV1 Pack Code detected · Tap to preview & import",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    } else if (extractedPreviewUrl != null && UrlUtils.isYouTubePlaylistUrl(extractedPreviewUrl)) {
                        Text(
                            text = if (UrlUtils.isMusicYouTubeUrl(extractedPreviewUrl)) {
                                "YouTube Music playlist · defaults to Music"
                            } else {
                                "YouTube playlist detected · queues all items"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = VaultColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    } else {
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clickable(enabled = isUrlValid) { submitCategory(VaultCategory.SFW) },
                            shape = RoundedCornerShape(22.dp),
                            fillColor = if (isUrlValid) VaultColors.GlassFillStrong else VaultColors.GlassFillSubtle,
                            borderColor = if (isUrlValid) config.specularBorderColor else config.defaultBorderColor,
                            specularAlpha = if (isUrlValid) 0.12f else 0.04f
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SmartDisplay,
                                contentDescription = "Save to Main Vault",
                                tint = if (isUrlValid) VaultColors.TextPrimary else VaultColors.TextTertiary,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clickable(enabled = isUrlValid) { submitCategory(VaultCategory.MUSIC) },
                            shape = RoundedCornerShape(22.dp),
                            fillColor = if (isUrlValid) VaultColors.GlassFillStrong else VaultColors.GlassFillSubtle,
                            borderColor = if (isUrlValid) config.specularBorderColor else config.defaultBorderColor,
                            specularAlpha = if (isUrlValid) 0.12f else 0.04f
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = "Save to Music",
                                tint = if (isUrlValid) VaultColors.TextPrimary else VaultColors.TextTertiary,
                                modifier = Modifier.size(25.dp)
                            )
                        }

                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clickable(enabled = isUrlValid) { submitCategory(VaultCategory.NSFW) },
                            shape = RoundedCornerShape(22.dp),
                            fillColor = if (isUrlValid) VaultColors.GlassFillStrong else VaultColors.GlassFillSubtle,
                            borderColor = if (isUrlValid) config.specularBorderColor else config.defaultBorderColor,
                            specularAlpha = if (isUrlValid) 0.12f else 0.04f
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Save privately",
                                tint = if (isUrlValid) VaultColors.TextPrimary else VaultColors.TextTertiary,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clickable(enabled = isUrlValid) {
                                    if (detectedPackCode != null) {
                                        openPackPreview(detectedPackCode)
                                    } else {
                                        val cleaned = UrlUtils.extractFirstUrl(urlText)
                                        if (cleaned == null) {
                                            onShowMessage("Paste a valid link first")
                                            requestFocusTick++
                                        } else {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onEnqueueGallery(cleaned)
                                            urlText = ""
                                            inputVisible = false
                                            keyboard?.hide()
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(22.dp),
                            fillColor = if (isUrlValid) VaultColors.GlassFillStrong else VaultColors.GlassFillSubtle,
                            borderColor = if (isUrlValid) config.specularBorderColor else config.defaultBorderColor,
                            specularAlpha = if (isUrlValid) 0.12f else 0.04f
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Save to Gallery",
                                tint = if (isUrlValid) VaultColors.TextPrimary else VaultColors.TextTertiary,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }
            }

            if (tasks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(28.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tasks, key = { it.id }) { task ->
                        DownloadQueueRow(
                            task = task,
                            onRetry = { onRetry(task) },
                            onDismiss = { onDismiss(task) },
                            onViewLog = { logTask = task }
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1.1f))
                Spacer(modifier = Modifier.height(92.dp))
            }
        }
    }

    // Full Copyable Error Log Modal
    logTask?.let { failed ->
        val fullLogText = failed.errorLog?.takeIf { it.isNotBlank() }
            ?: failed.errorMessage
            ?: "No error details available."
        Dialog(
            onDismissRequest = { logTask = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = { logTask = null }),
                contentAlignment = Alignment.Center
            ) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .fillMaxWidth()
                        .clickable(enabled = false) {},
                    shape = RoundedCornerShape(24.dp),
                    fillColor = VaultColors.GlassFillStrong,
                    borderColor = VaultColors.SubtleDanger.copy(alpha = 0.45f),
                    blurRadiusPx = 0f
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Download Error Log",
                            style = MaterialTheme.typography.titleMedium,
                            color = VaultColors.TextPrimary
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .background(Color(0xFF0A0A0C), RoundedCornerShape(14.dp))
                                .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = fullLogText,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                ),
                                color = VaultColors.TextSecondary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clickable {
                                        clipboard.setText(AnnotatedString(fullLogText))
                                        onShowMessage("Error log copied")
                                    },
                                shape = RoundedCornerShape(14.dp),
                                fillColor = VaultColors.GlassFillSubtle
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = VaultColors.TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Copy Log",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = VaultColors.TextPrimary
                                    )
                                }
                            }
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clickable {
                                        logTask = null
                                        onRetry(failed)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                fillColor = Color(0xE6FFFFFF),
                                borderColor = Color.Transparent,
                                specularAlpha = 0f
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = VaultColors.PitchBlack,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Retry",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = VaultColors.PitchBlack
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // RV1 Share Pack Preview & Import Dialog
    pendingPackItems?.let { items ->
        Dialog(
            onDismissRequest = { pendingPackItems = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = { pendingPackItems = null }),
                contentAlignment = Alignment.Center
            ) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .padding(horizontal = 22.dp)
                        .fillMaxWidth()
                        .clickable(enabled = false) {},
                    shape = RoundedCornerShape(24.dp),
                    fillColor = VaultColors.GlassFillStrong,
                    borderColor = config.specularBorderColor,
                    blurRadiusPx = 0f
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (items.size == 1) "Import 1 item from pack?" else "Import ${items.size} items from pack?",
                            style = MaterialTheme.typography.titleMedium,
                            color = VaultColors.TextPrimary
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .background(Color(0xFF0A0A0C), RoundedCornerShape(14.dp))
                                .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items.take(12).forEach { packItem ->
                                Text(
                                    text = "• ${packItem.title} (${packItem.category.name})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (items.size > 12) {
                                Text(
                                    text = "+${items.size - 12} more items",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VaultColors.TextTertiary
                                )
                            }
                        }
                        Text(
                            text = "Duplicates already in your vault will be skipped.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultColors.TextTertiary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PackImportTargetButton(
                                label = "Keep original",
                                primary = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    pendingPackItems = null
                                    urlText = ""
                                    inputVisible = false
                                    onImportPack(items, null)
                                }
                            )
                            PackImportTargetButton(
                                label = "Vault",
                                primary = false,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    pendingPackItems = null
                                    urlText = ""
                                    inputVisible = false
                                    onImportPack(items, VaultCategory.SFW)
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PackImportTargetButton(
                                label = "Private",
                                primary = false,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    pendingPackItems = null
                                    urlText = ""
                                    inputVisible = false
                                    onImportPack(items, VaultCategory.NSFW)
                                }
                            )
                            PackImportTargetButton(
                                label = "Music",
                                primary = false,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    pendingPackItems = null
                                    urlText = ""
                                    inputVisible = false
                                    onImportPack(items, VaultCategory.MUSIC)
                                }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pendingPackItems = null }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackImportTargetButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .background(
                if (primary) Color(0xE6FFFFFF) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(12.dp)
            )
            .border(
                width = 1.dp,
                color = if (primary) Color.Transparent else VaultColors.GlassBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) VaultColors.PitchBlack else VaultColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DownloadQueueRow(
    task: DownloadTaskEntity,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onViewLog: () -> Unit
) {
    val isNsfw = task.category == VaultCategory.NSFW
    val displayTitle = if (isNsfw) "Private item" else task.title.ifBlank { "${task.platform} item" }
    val statusText = when (task.status) {
        DownloadStatus.QUEUED -> "Queued"
        DownloadStatus.EXTRACTING -> "Preparing..."
        DownloadStatus.DOWNLOADING -> {
            val pct = (task.progress * 100).toInt().coerceIn(0, 100)
            val eta = FormatUtils.formatEta(task.etaSeconds)
            if (eta.isNotEmpty()) "$pct%  •  $eta" else "$pct%"
        }
        DownloadStatus.FAILED -> task.errorMessage?.take(90) ?: "Failed — tap log"
        DownloadStatus.COMPLETED -> "Saved"
    }

    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = task.status == DownloadStatus.FAILED, onClick = onViewLog),
        shape = RoundedCornerShape(18.dp),
        fillColor = VaultColors.GlassFillSubtle,
        borderColor = if (task.status == DownloadStatus.FAILED) {
            VaultColors.SubtleDanger.copy(alpha = 0.40f)
        } else {
            null
        },
        blurRadiusPx = 16f
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(32.dp),
                contentAlignment = Alignment.Center
            ) {
                when (task.status) {
                    DownloadStatus.QUEUED, DownloadStatus.EXTRACTING -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.dp,
                            color = VaultColors.TextPrimary.copy(alpha = 0.75f),
                            trackColor = Color.White.copy(alpha = 0.1f)
                        )
                    }
                    DownloadStatus.DOWNLOADING -> {
                        CircularProgressIndicator(
                            progress = { task.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.2.dp,
                            color = VaultColors.TextPrimary,
                            trackColor = Color.White.copy(alpha = 0.12f)
                        )
                    }
                    DownloadStatus.FAILED -> {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(VaultColors.SubtleDanger.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Article,
                                contentDescription = "View log",
                                tint = VaultColors.SubtleDanger,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    DownloadStatus.COMPLETED -> Unit
                }
                if (task.status != DownloadStatus.FAILED) {
                    Icon(
                        imageVector = if (isNsfw) Icons.Rounded.Lock else Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = VaultColors.TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = VaultColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (task.status == DownloadStatus.FAILED) VaultColors.SubtleDanger
                    else VaultColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (task.status == DownloadStatus.FAILED) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry",
                    tint = VaultColors.TextPrimary,
                    modifier = Modifier
                        .size(34.dp)
                        .clickable(onClick = onRetry)
                        .padding(6.dp)
                )
            }

            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss",
                tint = VaultColors.TextTertiary,
                modifier = Modifier
                    .size(32.dp)
                    .clickable(onClick = onDismiss)
                    .padding(6.dp)
            )
        }
    }
}
