package com.onlyillegal.reelvault.data.extractor

import com.onlyillegal.reelvault.data.db.MediaType
import java.io.File

data class ExtractedMedia(
    val mediaType: MediaType,
    val mediaFiles: List<File>, // Single video, single photo, or ordered carousel slides
    val thumbFile: File?,
    val title: String,
    val platform: String,
    val durationMs: Long,
    val fileSizeBytes: Long
)

class ExtractorException(
    message: String,
    val fullLog: String
) : Exception(message)

interface VideoExtractor {
    suspend fun ensureInitialized()

    suspend fun download(
        url: String,
        taskId: String,
        tempDir: File,
        cookiesFile: File?,
        referer: String? = null,
        userAgent: String? = null,
        cookieHeaderOverride: String? = null,
        audioOnly: Boolean = false,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): Result<ExtractedMedia>

    fun cancel(taskId: String)

    suspend fun updateExtractor(): Result<String>

    suspend fun resetBinariesAndUpdate(): Result<String>

    suspend fun expandPlaylistUrls(
        url: String,
        cookiesFile: File?
    ): Result<List<String>> = Result.success(emptyList())

    fun currentVersion(): String?
}
