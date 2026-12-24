package com.onlyillegal.reelvault.data.extractor

import android.content.Context
import android.media.MediaMetadataRetriever
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class YtDlpVideoExtractor(
    private val context: Context
) : VideoExtractor {

    private val initMutex = Mutex()
    @Volatile
    private var initialized = false

    override suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                initialized = true
            }
        }
    }

    override suspend fun download(
        url: String,
        taskId: String,
        tempDir: File,
        cookiesFile: File?,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): Result<ExtractedMedia> = withContext(Dispatchers.IO) {
        runCatching {
            val platform = UrlUtils.inferPlatform(url)
            val jobDir = File(tempDir, taskId).apply { mkdirs() }

            try {
                // Fast path for direct .mp4/.mov/.webm URLs
                if (UrlUtils.isDirectMediaUrl(url)) {
                    val out = downloadDirectMedia(url, jobDir, taskId, platform, onProgress)
                    if (out != null) return@runCatching out
                }

                ensureInitialized()
                onProgress(0f, 0L, "Extracting")

                val infoTitle = runCatching {
                    val infoReq = YoutubeDLRequest(url).apply {
                        addOption("--no-playlist")
                        if (cookiesFile != null && cookiesFile.exists() && cookiesFile.length() > 10L) {
                            addOption("--cookies", cookiesFile.absolutePath)
                        }
                    }
                    YoutubeDL.getInstance().getInfo(infoReq).title
                }.getOrNull().orEmpty().trim()

                val request = YoutubeDLRequest(url).apply {
                    addOption(
                        "-f",
                        "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best[ext=mp4]/best"
                    )
                    addOption("--merge-output-format", "mp4")
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("--write-thumbnail")
                    addOption("--convert-thumbnails", "jpg")
                    addOption("--restrict-filenames")
                    addOption("--newline")
                    addOption("--retries", "3")
                    addOption("--fragment-retries", "3")
                    addOption("--concurrent-fragments", "3")
                    addOption("-o", "${jobDir.absolutePath}/${taskId}.%(ext)s")
                    if (cookiesFile != null && cookiesFile.exists() && cookiesFile.length() > 10L) {
                        addOption("--cookies", cookiesFile.absolutePath)
                    }
                }

                YoutubeDL.getInstance().execute(request, taskId) { progress, etaInSeconds, line ->
                    val clamped = (progress / 100f).coerceIn(0f, 1f)
                    onProgress(clamped, etaInSeconds.coerceAtLeast(0L), line)
                }

                val videoFile = jobDir.listFiles()
                    ?.filter { f ->
                        f.isFile && f.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov", "m4v")
                    }
                    ?.maxByOrNull { it.length() }
                    ?: error("No playable video file was produced by extractor")

                val thumbFile = jobDir.listFiles()
                    ?.firstOrNull { f ->
                        f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp")
                    }

                val durationMs = readDurationMs(videoFile)
                val finalTitle = infoTitle.ifBlank { "$platform clip" }.take(120)

                ExtractedMedia(
                    videoFile = videoFile,
                    thumbFile = thumbFile,
                    title = finalTitle,
                    platform = platform,
                    durationMs = durationMs,
                    fileSizeBytes = videoFile.length()
                )
            } catch (t: Throwable) {
                jobDir.deleteRecursively()
                throw t
            }
        }
    }

    private fun downloadDirectMedia(
        urlStr: String,
        jobDir: File,
        taskId: String,
        platform: String,
        onProgress: (Float, Long, String) -> Unit
    ): ExtractedMedia? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) ReelVault/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return null
            }
            val total = conn.contentLengthLong
            val outFile = File(jobDir, "$taskId.mp4")
            var downloaded = 0L
            val startedAt = System.currentTimeMillis()
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            val pct = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                            val speed = downloaded / elapsedSec
                            val eta = if (speed > 0) ((total - downloaded) / speed).toLong() else 0L
                            onProgress(pct, eta, "Downloading")
                        }
                    }
                }
            }
            conn.disconnect()
            if (outFile.length() < 1024L) {
                outFile.delete()
                return null
            }
            val rawName = urlStr.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
            val title = rawName.replace('_', ' ').replace('-', ' ').trim().ifBlank { "$platform clip" }
            ExtractedMedia(
                videoFile = outFile,
                thumbFile = null,
                title = title.take(120),
                platform = platform,
                durationMs = readDurationMs(outFile),
                fileSizeBytes = outFile.length()
            )
        }.getOrNull()
    }

    override fun cancel(taskId: String) {
        runCatching {
            if (initialized) {
                YoutubeDL.getInstance().destroyProcessById(taskId)
            }
        }
    }

    override suspend fun updateExtractor(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context.applicationContext,
                YoutubeDL.UpdateChannel.NIGHTLY
            )
            val version = YoutubeDL.getInstance().versionName(context.applicationContext)
                ?: YoutubeDL.getInstance().version(context.applicationContext)
                ?: "nightly"
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Updated to $version"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already up to date ($version)"
                null -> "Checked ($version)"
            }
        }
    }

    override fun currentVersion(): String? {
        if (!initialized) return null
        return runCatching {
            YoutubeDL.getInstance().versionName(context.applicationContext)
                ?: YoutubeDL.getInstance().version(context.applicationContext)
        }.getOrNull()
    }

    private fun readDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
