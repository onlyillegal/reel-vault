package com.onlyillegal.reelvault.worker

import android.content.Context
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
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import com.onlyillegal.reelvault.data.extractor.VideoExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class DownloadScheduler(
    private val context: Context,
    private val taskDao: DownloadTaskDao,
    private val reelDao: ReelDao,
    private val extractor: VideoExtractor,
    private val appScope: CoroutineScope
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun enqueue(
        rawUrl: String,
        category: VaultCategory,
        onResult: ((queued: Boolean) -> Unit)? = null
    ) {
        val url = (UrlUtils.extractFirstUrl(rawUrl) ?: rawUrl).trim()
        if (!UrlUtils.isValidHttpUrl(url)) return

        val taskId = UUID.randomUUID().toString()
        val platform = UrlUtils.inferPlatform(url)
        val displayTitle = if (category == VaultCategory.NSFW) "Private clip" else "$platform clip"

        appScope.launch(Dispatchers.IO) {
            val duplicate = reelDao.findBySourceUrl(url.trim())
            if (duplicate != null) {
                withContext(Dispatchers.Main) {
                    onResult?.invoke(false)
                }
                return@launch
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
            dispatchWork(taskId, url, category)
            withContext(Dispatchers.Main) {
                onResult?.invoke(true)
            }
        }
    }

    fun retry(task: DownloadTaskEntity) {
        appScope.launch(Dispatchers.IO) {
            taskDao.updateProgress(
                id = task.id,
                status = DownloadStatus.QUEUED,
                progress = 0f,
                etaSeconds = 0L,
                title = if (task.category == VaultCategory.NSFW) "Private item" else task.title,
                errorMessage = null,
                errorLog = null
            )
            dispatchWork(task.id, task.url, task.category)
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

    private suspend fun dispatchWork(taskId: String, url: String, category: VaultCategory) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_TASK_ID to taskId,
                    DownloadWorker.KEY_URL to url,
                    DownloadWorker.KEY_CATEGORY to category.name
                )
            )
            .addTag("download_$taskId")
            .build()

        taskDao.updateWorkId(taskId, request.id.toString())
        workManager.enqueue(request)
    }
}
