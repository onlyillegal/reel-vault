package com.onlyillegal.reelvault.worker

import android.content.Context
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.onlyillegal.reelvault.data.db.DownloadStatus
import com.onlyillegal.reelvault.data.db.DownloadTaskDao
import com.onlyillegal.reelvault.data.db.DownloadTaskEntity
import com.onlyillegal.reelvault.data.db.ReelDao
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.SecureCookieStore
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import com.onlyillegal.reelvault.data.extractor.VideoExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DownloadScheduler(
    private val context: Context,
    private val taskDao: DownloadTaskDao,
    private val reelDao: ReelDao,
    private val extractor: VideoExtractor,
    private val appScope: CoroutineScope,
    private val secureCookieStore: SecureCookieStore? = null,
    private val tempDir: File? = null,
    private val cookiesEnabledProvider: (suspend () -> Boolean)? = null
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun enqueue(
        rawUrl: String,
        category: VaultCategory,
        referer: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        exportToGalleryOnly: Boolean = false,
        onMessage: ((String) -> Unit)? = null,
        onResult: ((queued: Boolean) -> Unit)? = null
    ) {
        val url = (UrlUtils.extractFirstUrl(rawUrl) ?: rawUrl).trim()
        if (!UrlUtils.isValidHttpUrl(url)) return

        // Handle YouTube & YouTube Music playlists (ignoring infinite RD Mix/Radio lists)
        if (UrlUtils.isYouTubePlaylistUrl(url)) {
            val effectiveCategory = if (!exportToGalleryOnly && UrlUtils.isMusicYouTubeUrl(url) && category == VaultCategory.SFW) {
                VaultCategory.MUSIC
            } else {
                category
            }
            appScope.launch(Dispatchers.IO) {
                withContext(Dispatchers.Main) {
                    val loadingMsg = "Loading playlist items..."
                    if (onMessage != null) onMessage(loadingMsg)
                    else Toast.makeText(context, loadingMsg, Toast.LENGTH_SHORT).show()
                }
                val cookiesAllowed = runCatching { cookiesEnabledProvider?.invoke() ?: false }.getOrDefault(false)
                val tempCookieFile = if (cookiesAllowed && secureCookieStore?.hasCookies() == true && tempDir != null) {
                    secureCookieStore.writeTempCookieCopy(tempDir, "pl_${UUID.randomUUID()}")
                } else {
                    null
                }
                val expanded = try {
                    extractor.expandPlaylistUrls(url, tempCookieFile)
                } finally {
                    runCatching { tempCookieFile?.delete() }
                }
                expanded.fold(
                    onSuccess = { urls ->
                        var queuedCount = 0
                        var skippedCount = 0
                        for (itemUrl in urls) {
                            if (!exportToGalleryOnly) {
                                val duplicate = reelDao.findBySourceUrl(itemUrl.trim())
                                if (duplicate != null) {
                                    skippedCount++
                                    continue
                                }
                            }
                            val taskId = UUID.randomUUID().toString()
                            val platform = UrlUtils.inferPlatform(itemUrl)
                            val displayTitle = when {
                                exportToGalleryOnly -> "$platform → Gallery"
                                effectiveCategory == VaultCategory.NSFW -> "Private clip"
                                effectiveCategory == VaultCategory.MUSIC -> "$platform track"
                                else -> "$platform clip"
                            }
                            taskDao.upsert(
                                DownloadTaskEntity(
                                    id = taskId,
                                    url = itemUrl,
                                    category = effectiveCategory,
                                    status = DownloadStatus.QUEUED,
                                    progress = 0f,
                                    title = displayTitle,
                                    platform = platform
                                )
                            )
                            dispatchWork(
                                taskId = taskId,
                                url = itemUrl,
                                category = effectiveCategory,
                                referer = referer,
                                userAgent = userAgent,
                                cookieHeader = cookieHeader,
                                exportToGalleryOnly = exportToGalleryOnly
                            )
                            queuedCount++
                        }
                        val msg = when {
                            urls.isEmpty() -> "Playlist is empty or unavailable"
                            queuedCount == 0 -> "All $skippedCount playlist items already saved"
                            exportToGalleryOnly -> "Queued $queuedCount playlist items to Gallery"
                            skippedCount > 0 -> "Queued $queuedCount playlist items ($skippedCount skipped)"
                            queuedCount == 1 -> "Queued 1 playlist item"
                            else -> "Queued $queuedCount playlist items"
                        }
                        withContext(Dispatchers.Main) {
                            if (onMessage != null) onMessage(msg)
                            else Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onResult?.invoke(queuedCount > 0)
                        }
                    },
                    onFailure = { err ->
                        val msg = err.message?.take(100) ?: "Failed to load playlist"
                        withContext(Dispatchers.Main) {
                            if (onMessage != null) onMessage(msg)
                            else Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onResult?.invoke(false)
                        }
                    }
                )
            }
            return
        }

        val taskId = UUID.randomUUID().toString()
        val platform = UrlUtils.inferPlatform(url)
        val displayTitle = when {
            exportToGalleryOnly -> "$platform → Gallery"
            category == VaultCategory.NSFW -> "Private clip"
            category == VaultCategory.MUSIC -> "$platform track"
            else -> "$platform clip"
        }

        appScope.launch(Dispatchers.IO) {
            if (!exportToGalleryOnly) {
                val duplicate = reelDao.findBySourceUrl(url.trim())
                if (duplicate != null) {
                    withContext(Dispatchers.Main) {
                        onMessage?.invoke("Already saved in vault")
                        onResult?.invoke(false)
                    }
                    return@launch
                }
            }
            val entity = DownloadTaskEntity(
                id = taskId,
                url = url,
                category = category,
                status = DownloadStatus.QUEUED,
                progress = 0f,
                title = displayTitle,
                platform = platform
            )
            taskDao.upsert(entity)
            dispatchWork(
                taskId = taskId,
                url = url,
                category = category,
                referer = referer,
                userAgent = userAgent,
                cookieHeader = cookieHeader,
                exportToGalleryOnly = exportToGalleryOnly
            )
            withContext(Dispatchers.Main) {
                val msg = when {
                    exportToGalleryOnly -> "Queued to Gallery"
                    category == VaultCategory.NSFW -> "Queued privately"
                    category == VaultCategory.MUSIC -> "Queued to Music"
                    else -> "Queued to vault"
                }
                onMessage?.invoke(msg)
                onResult?.invoke(true)
            }
        }
    }

    fun retry(task: DownloadTaskEntity) {
        val isGalleryTask = task.title.endsWith("→ Gallery")
        appScope.launch(Dispatchers.IO) {
            taskDao.updateProgress(
                id = task.id,
                status = DownloadStatus.QUEUED,
                progress = 0f,
                etaSeconds = 0L,
                title = if (task.category == VaultCategory.NSFW && !isGalleryTask) "Private item" else task.title,
                errorMessage = null,
                errorLog = null
            )
            dispatchWork(
                taskId = task.id,
                url = task.url,
                category = task.category,
                exportToGalleryOnly = isGalleryTask
            )
        }
    }

    fun cancel(task: DownloadTaskEntity) {
        extractor.cancel(task.id)
        task.workId?.let { workId ->
            runCatching { workManager.cancelWorkById(UUID.fromString(workId)) }
        }
        appScope.launch(Dispatchers.IO) {
            taskDao.deleteById(task.id)
        }
    }

    fun dismiss(taskId: String) {
        appScope.launch(Dispatchers.IO) {
            taskDao.deleteById(taskId)
        }
    }

    private suspend fun dispatchWork(
        taskId: String,
        url: String,
        category: VaultCategory,
        referer: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        exportToGalleryOnly: Boolean = false
    ) {
        val pairs = buildList<Pair<String, Any?>> {
            add(DownloadWorker.KEY_TASK_ID to taskId)
            add(DownloadWorker.KEY_URL to url)
            add(DownloadWorker.KEY_CATEGORY to category.name)
            add(DownloadWorker.KEY_EXPORT_TO_GALLERY_ONLY to exportToGalleryOnly)
            if (!referer.isNullOrBlank()) add(DownloadWorker.KEY_REFERER to referer)
            if (!userAgent.isNullOrBlank()) add(DownloadWorker.KEY_USER_AGENT to userAgent)
            if (!cookieHeader.isNullOrBlank()) add(DownloadWorker.KEY_COOKIE_HEADER to cookieHeader.take(4096))
        }
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(workDataOf(*pairs.toTypedArray()))
            .addTag("download_$taskId")
            .build()

        taskDao.updateWorkId(taskId, request.id.toString())
        workManager.enqueue(request)
    }
}
