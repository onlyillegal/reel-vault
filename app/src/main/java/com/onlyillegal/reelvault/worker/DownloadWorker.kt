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
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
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
        val notificationTitle = if (category == VaultCategory.NSFW) "Private clip" else "Saving clip"
        runCatching {
            setForeground(createForegroundInfo(taskId, notificationTitle, 0, indeterminate = true))
        }

        taskDao.updateProgress(
            id = taskId,
            status = DownloadStatus.EXTRACTING,
            progress = 0f,
            etaSeconds = 0L,
            title = if (category == VaultCategory.NSFW) "Private clip" else "",
            errorMessage = null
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
                    // Fire progress updates on non-blocking coroutine-safe path via runBlocking? No, use executor
                    app.backgroundScopeLaunch {
                        taskDao.updateProgress(
                            id = taskId,
                            status = if (progress > 0f) DownloadStatus.DOWNLOADING else DownloadStatus.EXTRACTING,
                            progress = progress,
                            etaSeconds = eta,
                            title = if (category == VaultCategory.NSFW) "Private clip" else "",
                            errorMessage = null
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
                val targetVideo = storage.videoFileFor(category, taskId)
                val targetThumb = storage.thumbFileFor(category, taskId)

                targetVideo.parentFile?.mkdirs()
                if (targetVideo.exists()) targetVideo.delete()
                if (!extracted.videoFile.renameTo(targetVideo)) {
                    extracted.videoFile.copyTo(targetVideo, overwrite = true)
                    extracted.videoFile.delete()
                }

                if (extracted.thumbFile != null && extracted.thumbFile.exists()) {
                    targetThumb.parentFile?.mkdirs()
                    if (targetThumb.exists()) targetThumb.delete()
                    if (!extracted.thumbFile.renameTo(targetThumb)) {
                        extracted.thumbFile.copyTo(targetThumb, overwrite = true)
                        extracted.thumbFile.delete()
                    }
                } else {
                    storage.generateThumbnailIfNeeded(targetVideo, targetThumb)
                }

                // Clean job temp directory immediately
                runCatching { File(storage.tempDir, taskId).deleteRecursively() }

                val finalDuration = if (extracted.durationMs > 0L) {
                    extracted.durationMs
                } else {
                    storage.readDurationMs(targetVideo)
                }

                val entity = ReelEntity(
                    id = taskId,
                    category = category,
                    sourceUrl = url,
                    platform = extracted.platform,
                    title = extracted.title,
                    localVideoPath = targetVideo.absolutePath,
                    thumbPath = targetThumb.takeIf { it.exists() }?.absolutePath.orEmpty(),
                    durationMs = finalDuration,
                    fileSizeBytes = targetVideo.length(),
                    createdAt = System.currentTimeMillis()
                )
                reelDao.insert(entity)

                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    etaSeconds = 0L,
                    title = if (category == VaultCategory.NSFW) "Private clip" else extracted.title,
                    errorMessage = null
                )
                Result.success()
            },
            onFailure = { error ->
                runCatching { File(storage.tempDir, taskId).deleteRecursively() }
                taskDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.FAILED,
                    progress = 0f,
                    etaSeconds = 0L,
                    title = if (category == VaultCategory.NSFW) "Private clip" else "",
                    errorMessage = error.message?.take(180) ?: "Download failed"
                )
                Result.failure()
            }
        )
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
