package com.onlyillegal.reelvault.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.onlyillegal.reelvault.MainActivity
import com.onlyillegal.reelvault.ReelVaultApp
import com.onlyillegal.reelvault.data.db.DownloadStatus
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.ExtractorException
import kotlinx.coroutines.flow.first
import java.io.File

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val categoryName = inputData.getString(KEY_CATEGORY) ?: VaultCategory.SFW.name
        val category = runCatching { VaultCategory.valueOf(categoryName) }.getOrDefault(VaultCategory.SFW)
        val exportToGalleryOnly = inputData.getBoolean(KEY_EXPORT_TO_GALLERY_ONLY, false)
        val isPrivate = !exportToGalleryOnly && category == VaultCategory.NSFW
        val referer = inputData.getString(KEY_REFERER)?.takeIf { it.isNotBlank() }
        val userAgent = inputData.getString(KEY_USER_AGENT)?.takeIf { it.isNotBlank() }
        val cookieHeaderOverride = inputData.getString(KEY_COOKIE_HEADER)?.takeIf { it.isNotBlank() }

        val app = applicationContext as ReelVaultApp
        val taskDao = app.database.downloadTaskDao()
        val reelDao = app.database.reelDao()
        val storage = app.storageManager
        val extractor = app.extractor
        val settings = app.preferences.settingsFlow.first()

        ensureChannel()
        val progressNotifId = taskId.hashCode()
        val resultNotifId = progressNotifId xor 0x55AA
        val activeTitle = when {
            exportToGalleryOnly -> "Saving to Gallery..."
            isPrivate -> "Downloading private item..."
            category == VaultCategory.MUSIC -> "Downloading track..."
            else -> "Downloading item..."
        }

        try {
            runCatching {
                setForeground(
                    createForegroundInfo(
                        notifId = progressNotifId,
                        title = activeTitle,
                        contentText = "Preparing...",
                        progress = 0,
                        indeterminate = true,
                        category = category
                    )
                )
            }

            taskDao.updateProgress(
                id = taskId,
                status = DownloadStatus.EXTRACTING,
                progress = 0f,
                etaSeconds = 0L,
                title = when {
                    exportToGalleryOnly -> "Saving to Gallery..."
                    isPrivate -> "Private item"
                    else -> ""
                },
                errorMessage = null,
                errorLog = null
            )

            var lastDbUpdate = 0L
            var lastNotifUpdate = 0L

            val tempCookieFile = if (settings.cookiesEnabled && app.secureCookieStore.hasCookies()) {
                app.secureCookieStore.writeTempCookieCopy(storage.tempDir, taskId)
            } else {
                null
            }

            val result = try {
                extractor.download(
                    url = url,
                    taskId = taskId,
                    tempDir = storage.tempDir,
                    cookiesFile = tempCookieFile,
                    referer = referer,
                    userAgent = userAgent,
                    cookieHeaderOverride = cookieHeaderOverride,
                    audioOnly = !exportToGalleryOnly && category == VaultCategory.MUSIC,
                    onProgress = { progress, eta, statusLine ->
                        val now = System.currentTimeMillis()
                        val isMuxing = statusLine.contains("Merger", ignoreCase = true) ||
                            statusLine.contains("Merging", ignoreCase = true) ||
                            statusLine.contains("ffmpeg", ignoreCase = true) ||
                            statusLine.contains("Muxing", ignoreCase = true) ||
                            statusLine.contains("ExtractAudio", ignoreCase = true)
                        val isExtracting = progress <= 0f && !isMuxing
                        val pct = (progress * 100).toInt().coerceIn(0, 100)

                        if (now - lastDbUpdate > 280L || progress >= 0.99f || isMuxing) {
                            lastDbUpdate = now
                            app.backgroundScopeLaunch {
                                taskDao.updateProgress(
                                    id = taskId,
                                    status = if (progress > 0f) DownloadStatus.DOWNLOADING else DownloadStatus.EXTRACTING,
                                    progress = progress,
                                    etaSeconds = eta,
                                    title = if (isPrivate) "Private item" else "",
                                    errorMessage = null,
                                    errorLog = null
                                )
                            }
                        }

                        if (now - lastNotifUpdate > 550L || isMuxing || pct == 100) {
                            lastNotifUpdate = now
                            val text = when {
                                isMuxing -> if (isPrivate) "Processing..." else "Processing audio/video..."
                                isExtracting -> "Preparing..."
                                eta > 0L -> "$pct% • ${eta}s left"
                                else -> "$pct%"
                            }
                            postNotificationSafe(
                                notifId = progressNotifId,
                                notification = buildProgressNotification(
                                    notifId = progressNotifId,
                                    title = activeTitle,
                                    contentText = text,
                                    progress = pct,
                                    indeterminate = isMuxing || isExtracting,
                                    category = category
                                )
                            )
                        }
                    }
                )
            } finally {
                runCatching { tempCookieFile?.delete() }
            }

        return result.fold(
            onSuccess = { extracted ->
                if (exportToGalleryOnly) {
                    val exportResult = storage.exportExtractedFilesToGallery(
                        files = extracted.mediaFiles,
                        mediaType = extracted.mediaType,
                        title = extracted.title,
                        id = taskId
                    )
                    // Always delete temporary app-private files after gallery export
                    runCatching { File(storage.tempDir, taskId).deleteRecursively() }
                    extracted.mediaFiles.forEach { f -> runCatching { f.delete() } }
                    extracted.thumbFile?.let { f -> runCatching { f.delete() } }

                    val exported = exportResult.getOrElse { err ->
                        val shortErr = err.message?.take(160) ?: "Gallery export failed"
                        taskDao.updateProgress(
                            id = taskId,
                            status = DownloadStatus.FAILED,
                            progress = 0f,
                            etaSeconds = 0L,
                            title = "${extracted.platform} → Gallery",
                            errorMessage = shortErr,
                            errorLog = err.stackTraceToString().take(4000)
                        )
                        cancelNotificationSafe(progressNotifId)
                        postNotificationSafe(
                            notifId = resultNotifId,
                            notification = buildFinalNotification(
                                notifId = resultNotifId,
                                title = "Gallery save failed",
                                contentText = shortErr,
                                isError = true,
                                category = category
                            )
                        )
                        return@fold Result.failure()
                    }

                    taskDao.updateProgress(
                        id = taskId,
                        status = DownloadStatus.COMPLETED,
                        progress = 1f,
                        etaSeconds = 0L,
                        title = "${extracted.title.ifBlank { extracted.platform }} → Gallery",
                        errorMessage = null,
                        errorLog = null
                    )

                    val firstExport = exported.firstOrNull()
                    val galleryDoneText = when {
                        exported.size > 1 -> "Saved ${exported.size} items to Gallery"
                        extracted.mediaType == MediaType.AUDIO -> extracted.title.take(64).ifBlank { "Saved to Music/ReelVault" }
                        extracted.mediaType == MediaType.PHOTO -> extracted.title.take(64).ifBlank { "Saved to Pictures/ReelVault" }
                        else -> extracted.title.take(64).ifBlank { "Saved to Movies/ReelVault" }
                    }
                    val openIntent = buildOpenGalleryPendingIntent(
                        notifId = resultNotifId,
                        savedUri = firstExport?.first,
                        mimeType = firstExport?.second
                    )
                    cancelNotificationSafe(progressNotifId)
                    postNotificationSafe(
                        notifId = resultNotifId,
                        notification = buildFinalNotification(
                            notifId = resultNotifId,
                            title = "Saved to Gallery",
                            contentText = galleryDoneText,
                            isError = false,
                            category = category,
                            contentIntentOverride = openIntent
                        )
                    )
                    return@fold Result.success()
                }

                val savedPaths = mutableListOf<String>()
                var totalBytes = 0L

                if (extracted.mediaType == MediaType.AUDIO || category == VaultCategory.MUSIC) {
                    val srcAudio = extracted.mediaFiles.first()
                    val ext = srcAudio.extension.lowercase().ifBlank { "m4a" }
                    val targetAudio = storage.audioFileFor(category, taskId, ext)
                    moveFile(srcAudio, targetAudio)
                    savedPaths.add(targetAudio.absolutePath)
                    totalBytes = targetAudio.length()

                    val targetThumb = storage.thumbFileFor(category, taskId)
                    if (extracted.thumbFile != null && extracted.thumbFile.exists()) {
                        moveFile(extracted.thumbFile, targetThumb)
                    }

                    val finalDuration = if (extracted.durationMs > 0L) {
                        extracted.durationMs
                    } else {
                        storage.readDurationMs(targetAudio)
                    }

                    reelDao.insert(
                        ReelEntity(
                            id = taskId,
                            category = category,
                            sourceUrl = url,
                            platform = extracted.platform,
                            title = extracted.title,
                            localVideoPath = targetAudio.absolutePath,
                            thumbPath = targetThumb.takeIf { it.exists() }?.absolutePath.orEmpty(),
                            durationMs = finalDuration,
                            fileSizeBytes = totalBytes,
                            createdAt = System.currentTimeMillis(),
                            mediaType = MediaType.AUDIO,
                            carouselPaths = ""
                        )
                    )
                } else if (extracted.mediaType == MediaType.VIDEO) {
                    val srcVideo = extracted.mediaFiles.first()
                    val ext = srcVideo.extension.lowercase().ifBlank { "mp4" }
                    val targetVideo = storage.videoFileFor(category, taskId, ext)
                    moveFile(srcVideo, targetVideo)
                    savedPaths.add(targetVideo.absolutePath)
                    totalBytes = targetVideo.length()

                    val targetThumb = storage.thumbFileFor(category, taskId)
                    if (extracted.thumbFile != null && extracted.thumbFile.exists()) {
                        moveFile(extracted.thumbFile, targetThumb)
                    } else {
                        storage.generateThumbnailIfNeeded(targetVideo, targetThumb)
                    }

                    val finalDuration = if (extracted.durationMs > 0L) {
                        extracted.durationMs
                    } else {
                        storage.readDurationMs(targetVideo)
                    }
                    val (videoWidth, videoHeight) = storage.readVideoDimensions(targetVideo)

                    reelDao.insert(
                        ReelEntity(
                            id = taskId,
                            category = category,
                            sourceUrl = url,
                            platform = extracted.platform,
                            title = extracted.title,
                            localVideoPath = targetVideo.absolutePath,
                            thumbPath = targetThumb.takeIf { it.exists() }?.absolutePath.orEmpty(),
                            durationMs = finalDuration,
                            fileSizeBytes = totalBytes,
                            createdAt = System.currentTimeMillis(),
                            mediaType = MediaType.VIDEO,
                            carouselPaths = "",
                            width = videoWidth,
                            height = videoHeight
                        )
                    )
                } else {
                    val videoExts = setOf("mp4", "mkv", "webm", "mov", "m4v")
                    extracted.mediaFiles.forEachIndexed { idx, srcSlide ->
                        val ext = srcSlide.extension.lowercase().ifBlank { "jpg" }
                        val targetSlide = storage.photoFileFor(category, taskId, idx, ext)
                        moveFile(srcSlide, targetSlide)
                        savedPaths.add(targetSlide.absolutePath)
                        totalBytes += targetSlide.length()
                    }
                    val primarySlide = savedPaths.first()
                    val primaryFile = File(primarySlide)
                    val thumbPath = if (primaryFile.extension.lowercase() in videoExts) {
                        val generated = storage.thumbFileFor(category, taskId)
                        storage.generateThumbnailIfNeeded(primaryFile, generated)
                        generated.takeIf { it.exists() }?.absolutePath ?: primarySlide
                    } else {
                        primarySlide
                    }
                    reelDao.insert(
                        ReelEntity(
                            id = taskId,
                            category = category,
                            sourceUrl = url,
                            platform = extracted.platform,
                            title = extracted.title,
                            localVideoPath = primarySlide,
                            thumbPath = thumbPath,
                            durationMs = 0L,
                            fileSizeBytes = totalBytes,
                            createdAt = System.currentTimeMillis(),
                            mediaType = MediaType.PHOTO,
                            carouselPaths = if (savedPaths.size > 1) savedPaths.joinToString("|") else ""
                        )
                    )
                }

                runCatching { File(storage.tempDir, taskId).deleteRecursively() }

                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    etaSeconds = 0L,
                    title = if (isPrivate) "Private item" else extracted.title,
                    errorMessage = null,
                    errorLog = null
                )

                val doneTitle = when {
                    isPrivate -> "Private item saved"
                    category == VaultCategory.MUSIC -> "Track saved"
                    else -> "Download complete"
                }
                val doneText = when {
                    isPrivate -> "Saved to locked vault"
                    category == VaultCategory.MUSIC -> extracted.title.take(64).ifBlank { "Saved to Music" }
                    extracted.mediaFiles.size > 1 -> "Saved ${extracted.mediaFiles.size} photos to vault"
                    else -> extracted.title.take(64).ifBlank { "Saved to vault" }
                }
                cancelNotificationSafe(progressNotifId)
                postNotificationSafe(
                    notifId = resultNotifId,
                    notification = buildFinalNotification(
                        notifId = resultNotifId,
                        title = doneTitle,
                        contentText = doneText,
                        isError = false,
                        category = category
                    )
                )
                Result.success()
            },
            onFailure = { error ->
                runCatching { File(storage.tempDir, taskId).deleteRecursively() }
                val fullLog = if (error is ExtractorException) {
                    error.fullLog
                } else {
                    error.stackTraceToString().take(4000)
                }
                val shortErr = error.message?.take(160) ?: "Download failed"
                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.FAILED,
                    progress = 0f,
                    etaSeconds = 0L,
                    title = if (isPrivate) "Private item" else "",
                    errorMessage = shortErr,
                    errorLog = fullLog
                )

                val failTitle = if (isPrivate) "Private download failed" else "Download failed"
                val failText = if (isPrivate) "Tap app to retry or inspect log" else shortErr
                cancelNotificationSafe(progressNotifId)
                postNotificationSafe(
                    notifId = resultNotifId,
                    notification = buildFinalNotification(
                        notifId = resultNotifId,
                        title = failTitle,
                        contentText = failText,
                        isError = true,
                        category = category
                    )
                )
                Result.failure()
            }
        )
        } finally {
            cancelNotificationSafe(progressNotifId)
        }
    }

    private fun moveFile(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun postNotificationSafe(notifId: Int, notification: android.app.Notification) {
        if (!canPostNotifications()) return
        runCatching {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            nm.notify(notifId, notification)
        }
    }

    private fun cancelNotificationSafe(notifId: Int) {
        runCatching {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            nm.cancel(notifId)
        }
    }

    private fun buildOpenTabPendingIntent(notifId: Int, category: VaultCategory): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, category.name)
        }
        return PendingIntent.getActivity(
            applicationContext,
            (category.name + "_" + notifId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildOpenGalleryPendingIntent(
        notifId: Int,
        savedUri: Uri?,
        mimeType: String?
    ): PendingIntent {
        val viewIntent = if (savedUri != null) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(savedUri, mimeType ?: "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val safeIntent = if (viewIntent.resolveActivity(applicationContext.packageManager) != null) {
            viewIntent
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                data = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return PendingIntent.getActivity(
            applicationContext,
            ("gallery_$notifId").hashCode(),
            safeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createForegroundInfo(
        notifId: Int,
        title: String,
        contentText: String,
        progress: Int,
        indeterminate: Boolean,
        category: VaultCategory
    ): ForegroundInfo {
        val notification = buildProgressNotification(notifId, title, contentText, progress, indeterminate, category)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notifId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun buildProgressNotification(
        notifId: Int,
        title: String,
        contentText: String,
        progress: Int,
        indeterminate: Boolean,
        category: VaultCategory
    ) = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setContentText(contentText)
        .setContentIntent(buildOpenTabPendingIntent(notifId, category))
        .setProgress(100, progress, indeterminate)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()

    private fun buildFinalNotification(
        notifId: Int,
        title: String,
        contentText: String,
        isError: Boolean,
        category: VaultCategory,
        contentIntentOverride: PendingIntent? = null
    ) = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(
            if (isError) android.R.drawable.stat_notify_error
            else android.R.drawable.stat_sys_download_done
        )
        .setContentTitle(title)
        .setContentText(contentText)
        .setContentIntent(contentIntentOverride ?: buildOpenTabPendingIntent(notifId, category))
        .setAutoCancel(true)
        .setOngoing(false)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()

    private fun ensureChannel() {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_URL = "url"
        const val KEY_CATEGORY = "category"
        const val KEY_EXPORT_TO_GALLERY_ONLY = "export_to_gallery_only"
        const val KEY_REFERER = "referer"
        const val KEY_USER_AGENT = "user_agent"
        const val KEY_COOKIE_HEADER = "cookie_header"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val CHANNEL_ID = "reel_vault_downloads"
    }
}
