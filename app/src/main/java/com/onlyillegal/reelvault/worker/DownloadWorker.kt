package com.onlyillegal.reelvault.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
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

        val app = applicationContext as ReelVaultApp
        val taskDao = app.database.downloadTaskDao()
        val reelDao = app.database.reelDao()
        val storage = app.storageManager
        val extractor = app.extractor
        val settings = app.preferences.settingsFlow.first()

        ensureChannel()
        val notificationTitle = if (category == VaultCategory.NSFW) "Private item" else "Saving item"
        runCatching {
            setForeground(createForegroundInfo(taskId, notificationTitle, 0, indeterminate = true))
        }

        taskDao.updateProgress(
            id = taskId,
            status = DownloadStatus.EXTRACTING,
            progress = 0f,
            etaSeconds = 0L,
            title = if (category == VaultCategory.NSFW) "Private item" else "",
            errorMessage = null,
            errorLog = null
        )

        var lastDbUpdate = 0L
        var lastNotifUpdate = 0L

        val cookies = if (settings.cookiesEnabled && storage.hasCookies()) {
            storage.cookiesFile
        } else {
            null
        }

        val result = extractor.download(
            url = url,
            taskId = taskId,
            tempDir = storage.tempDir,
            cookiesFile = cookies,
            onProgress = { progress, eta, _ ->
                val now = System.currentTimeMillis()
                if (now - lastDbUpdate > 300L || progress >= 0.99f) {
                    lastDbUpdate = now
                    app.backgroundScopeLaunch {
                        taskDao.updateProgress(
                            id = taskId,
                            status = if (progress > 0f) DownloadStatus.DOWNLOADING else DownloadStatus.EXTRACTING,
                            progress = progress,
                            etaSeconds = eta,
                            title = if (category == VaultCategory.NSFW) "Private item" else "",
                            errorMessage = null,
                            errorLog = null
                        )
                    }
                }
                if (now - lastNotifUpdate > 750L) {
                    lastNotifUpdate = now
                    val pct = (progress * 100).toInt().coerceIn(0, 100)
                    runCatching {
                        val nm = applicationContext.getSystemService(NotificationManager::class.java)
                        nm.notify(
                            taskId.hashCode(),
                            buildNotification(notificationTitle, pct, indeterminate = pct == 0)
                        )
                    }
                }
            }
        )

        return result.fold(
            onSuccess = { extracted ->
                val savedPaths = mutableListOf<String>()
                var totalBytes = 0L

                if (extracted.mediaType == MediaType.VIDEO) {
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
                            carouselPaths = ""
                        )
                    )
                } else {
                    // Photo or multi-photo carousel — keep exact untouched original files
                    extracted.mediaFiles.forEachIndexed { idx, srcPhoto ->
                        val ext = srcPhoto.extension.lowercase().ifBlank { "jpg" }
                        val targetPhoto = storage.photoFileFor(category, taskId, idx, ext)
                        moveFile(srcPhoto, targetPhoto)
                        savedPaths.add(targetPhoto.absolutePath)
                        totalBytes += targetPhoto.length()
                    }
                    val primaryPhoto = savedPaths.first()
                    reelDao.insert(
                        ReelEntity(
                            id = taskId,
                            category = category,
                            sourceUrl = url,
                            platform = extracted.platform,
                            title = extracted.title,
                            localVideoPath = primaryPhoto,
                            thumbPath = primaryPhoto,
                            durationMs = 0L,
                            fileSizeBytes = totalBytes,
                            createdAt = System.currentTimeMillis(),
                            mediaType = MediaType.PHOTO,
                            carouselPaths = if (savedPaths.size > 1) savedPaths.joinToString("|") else ""
                        )
                    )
                }

                // Clean temp folder immediately
                runCatching { File(storage.tempDir, taskId).deleteRecursively() }

                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    etaSeconds = 0L,
                    title = if (category == VaultCategory.NSFW) "Private item" else extracted.title,
                    errorMessage = null,
                    errorLog = null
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
                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.FAILED,
                    progress = 0f,
                    etaSeconds = 0L,
                    title = if (category == VaultCategory.NSFW) "Private item" else "",
                    errorMessage = error.message?.take(160) ?: "Download failed",
                    errorLog = fullLog
                )
                Result.failure()
            }
        )
    }

    private fun moveFile(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    private fun createForegroundInfo(
        taskId: String,
        title: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = buildNotification(title, progress, indeterminate)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                taskId.hashCode(),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(taskId.hashCode(), notification)
        }
    }

    private fun buildNotification(title: String, progress: Int, indeterminate: Boolean) =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Preparing..." else "$progress%")
            .setProgress(100, progress, indeterminate)
            .setOngoing(true)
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
        const val CHANNEL_ID = "reel_vault_downloads"
    }
}
