package com.onlyillegal.reelvault.data.extractor

import java.io.File

data class ExtractedMedia(
    val videoFile: File,
    val thumbFile: File?,
    val title: String,
    val platform: String,
    val durationMs: Long,
    val fileSizeBytes: Long
)

interface VideoExtractor {
    suspend fun ensureInitialized()

    suspend fun download(
        url: String,
        taskId: String,
        tempDir: File,
        cookiesFile: File?,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): Result<ExtractedMedia>

    fun cancel(taskId: String)

    suspend fun updateExtractor(): Result<String>

    fun currentVersion(): String?
}
