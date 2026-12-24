package com.onlyillegal.reelvault.data.extractor

import android.content.Context
import android.media.MediaMetadataRetriever
import com.onlyillegal.reelvault.data.db.MediaType
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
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

    private val videoExts = setOf("mp4", "mkv", "webm", "mov", "m4v")
    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
    private val browserUserAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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
        val logBuilder = StringBuilder()
        val platform = UrlUtils.inferPlatform(url)
        val jobDir = File(tempDir, taskId).apply {
            deleteRecursively()
            mkdirs()
        }

        val validCookies = cookiesFile?.takeIf { it.exists() && it.length() > 10L }
        val cookieHeader = validCookies?.let { buildCookieHeaderForUrl(it, url) }

        logBuilder.appendLine("=== ReelVault Download Log ===")
        logBuilder.appendLine("Platform: $platform")
        logBuilder.appendLine("URL: $url")
        logBuilder.appendLine("Cookies: ${if (validCookies != null) "present (${validCookies.length()} B)" else "none"}")

        runCatching {
            // 1. Direct Image fast path (zero compression, untouched original bytes)
            if (UrlUtils.isDirectImageUrl(url)) {
                logBuilder.appendLine("[Strategy] Direct image download")
                val out = downloadDirectImage(url, jobDir, taskId, 0, cookieHeader)
                if (out != null) {
                    return@runCatching ExtractedMedia(
                        mediaType = MediaType.PHOTO,
                        mediaFiles = listOf(out),
                        thumbFile = out,
                        title = filenameTitleFromUrl(url, "$platform photo"),
                        platform = platform,
                        durationMs = 0L,
                        fileSizeBytes = out.length()
                    )
                }
            }

            // 2. Direct Video fast path (zero compression, untouched original bytes)
            if (UrlUtils.isDirectMediaUrl(url)) {
                logBuilder.appendLine("[Strategy] Direct video download")
                val out = downloadDirectVideo(url, jobDir, taskId, platform, cookieHeader, onProgress)
                if (out != null) return@runCatching out
            }

            // 3. Primary yt-dlp execution (with platform-specific strategy & fallbacks)
            ensureInitialized()
            onProgress(0f, 0L, "Extracting")
            logBuilder.appendLine("yt-dlp version: ${currentVersion() ?: "unknown"}")

            val attempts = buildYtDlpAttempts(url)
            var lastError: Throwable? = null

            for ((idx, extraArgs) in attempts.withIndex()) {
                // Clean any partial debris from previous failed attempt
                jobDir.listFiles()?.forEach { it.deleteRecursively() }
                logBuilder.appendLine("\n[Attempt ${idx + 1}/${attempts.size}] extraArgs=$extraArgs")
                try {
                    val result = executeYtDlpAttempt(
                        url = url,
                        taskId = taskId,
                        jobDir = jobDir,
                        platform = platform,
                        cookiesFile = validCookies,
                        extraArgs = extraArgs,
                        onProgress = onProgress,
                        logBuilder = logBuilder
                    )
                    if (result != null) {
                        return@runCatching result
                    }
                } catch (t: Throwable) {
                    lastError = t
                    val msg = t.message.orEmpty()
                    logBuilder.appendLine("ERROR: $msg")
                    if (msg.contains("WARNING: Your yt-dlp version", ignoreCase = true) ||
                        msg.contains("is older than", ignoreCase = true)
                    ) {
                        logBuilder.appendLine(
                            "HINT: yt-dlp is outdated. Open Settings -> Update Extractor (Nightly) and retry."
                        )
                    }
                }
            }

            // 4. Platform-specific photo / gallery / carousel fallbacks (full original resolution)
            if (UrlUtils.isRedditUrl(url)) {
                logBuilder.appendLine("\n[Fallback] Reddit JSON API (videos, single photos & galleries)")
                val redditMedia = tryRedditJsonFallback(url, jobDir, taskId, cookieHeader, onProgress, logBuilder)
                if (redditMedia != null) return@runCatching redditMedia
            }

            if (UrlUtils.isInstagramUrl(url)) {
                logBuilder.appendLine("\n[Fallback] Instagram page/embed photo & carousel extractor")
                val igMedia = tryInstagramFallback(url, jobDir, taskId, cookieHeader, onProgress, logBuilder)
                if (igMedia != null) return@runCatching igMedia
            }

            // All strategies failed — surface concise message + FULL copyable log
            jobDir.deleteRecursively()
            val summary = buildFriendlyErrorSummary(platform, lastError?.message, validCookies != null)
            throw ExtractorException(summary, logBuilder.toString().trim())
        }.onFailure { err ->
            jobDir.deleteRecursively()
            if (err !is ExtractorException) {
                logBuilder.appendLine("UNCAUGHT: ${err.message}")
            }
        }
    }

    private fun buildYtDlpAttempts(url: String): List<List<Pair<String, String?>>> {
        return when {
            UrlUtils.isYouTubeUrl(url) -> listOf(
                emptyList(),
                listOf("--extractor-args" to "youtube:player_client=tv,web_embedded"),
                listOf("--extractor-args" to "youtube:player_client=android,web")
            )
            UrlUtils.isInstagramUrl(url) -> listOf(
                listOf("--user-agent" to browserUserAgent),
                listOf(
                    "--user-agent" to "Instagram 312.0.0.34.111 Android (33/13; 420dpi; 1080x2400; Google/google; Pixel 7; panther; panther; en_US; 552503421)"
                )
            )
            UrlUtils.isRedditUrl(url) -> listOf(
                listOf("--user-agent" to browserUserAgent),
                emptyList()
            )
            else -> listOf(emptyList())
        }
    }

    private fun executeYtDlpAttempt(
        url: String,
        taskId: String,
        jobDir: File,
        platform: String,
        cookiesFile: File?,
        extraArgs: List<Pair<String, String?>>,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        val isInstagram = UrlUtils.isInstagramUrl(url)
        val request = YoutubeDLRequest(url).apply {
            // Strictly highest original video + audio streams (no compression or downscaling)
            addOption("-f", "bestvideo+bestaudio/best")
            addOption("--merge-output-format", "mp4")
            // Allow Instagram carousels to download all slides; skip playlists on YouTube etc.
            if (!isInstagram) {
                addOption("--no-playlist")
            }
            addOption("--no-mtime")
            addOption("--write-thumbnail")
            addOption("--convert-thumbnails", "jpg")
            addOption("--write-info-json")
            addOption("--restrict-filenames")
            addOption("--newline")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--concurrent-fragments", "3")
            addOption("--no-check-certificates")
            addOption("-o", "${jobDir.absolutePath}/${taskId}_%(autonumber)03d.%(ext)s")

            if (cookiesFile != null) {
                addOption("--cookies", cookiesFile.absolutePath)
            }

            extraArgs.forEach { (k, v) ->
                if (v != null) addOption(k, v) else addOption(k)
            }
        }

        val response = YoutubeDL.getInstance().execute(request, taskId) { progress, etaInSeconds, line ->
            val clamped = (progress / 100f).coerceIn(0f, 1f)
            onProgress(clamped, etaInSeconds.coerceAtLeast(0L), line)
        }

        if (response.err.isNotBlank()) {
            logBuilder.appendLine("STDERR: ${response.err.take(2500)}")
        }
        if (response.out.isNotBlank()) {
            logBuilder.appendLine("STDOUT: ${response.out.take(1500)}")
        }

        // Collect all downloaded videos (preferred) or original images
        val allFiles = jobDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
        val videoFiles = allFiles.filter { it.extension.lowercase() in videoExts && it.length() > 1024L }
        val infoTitle = readTitleFromInfoJson(allFiles.firstOrNull { it.extension.equals("json", true) })

        if (videoFiles.isNotEmpty()) {
            val primaryVideo = videoFiles.maxByOrNull { it.length() }!!
            val thumbFile = allFiles.firstOrNull { it.extension.lowercase() in imageExts && it.length() > 1024L }
            val durationMs = readDurationMs(primaryVideo)
            return ExtractedMedia(
                mediaType = MediaType.VIDEO,
                mediaFiles = listOf(primaryVideo),
                thumbFile = thumbFile,
                title = infoTitle.ifBlank { "$platform clip" }.take(120),
                platform = platform,
                durationMs = durationMs,
                fileSizeBytes = primaryVideo.length()
            )
        }

        // If yt-dlp saved photos directly (no video), treat them as full-res photos / carousel
        val imageFiles = allFiles.filter {
            it.extension.lowercase() in imageExts && it.length() > 4096L
        }
        if (imageFiles.isNotEmpty()) {
            return ExtractedMedia(
                mediaType = MediaType.PHOTO,
                mediaFiles = imageFiles,
                thumbFile = imageFiles.first(),
                title = infoTitle.ifBlank { "$platform photo" }.take(120),
                platform = platform,
                durationMs = 0L,
                fileSizeBytes = imageFiles.sumOf { it.length() }
            )
        }

        return null
    }

    private fun tryRedditJsonFallback(
        url: String,
        jobDir: File,
        taskId: String,
        cookieHeader: String?,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        return runCatching {
            val cleanUrl = url.substringBefore('?').trimEnd('/')
            val jsonUrl = if (cleanUrl.endsWith(".json")) "$cleanUrl?raw_json=1" else "$cleanUrl.json?raw_json=1"
            val body = httpGetString(jsonUrl, cookieHeader, "android:com.onlyillegal.reelvault:1.0")
                ?: return null

            val rootArr = JSONArray(body)
            val post = rootArr.getJSONObject(0)
                .getJSONObject("data")
                .getJSONArray("children")
                .getJSONObject(0)
                .getJSONObject("data")

            val title = post.optString("title", "Reddit post").take(120)

            // 1. Multi-photo Reddit Gallery
            val galleryData = post.optJSONObject("gallery_data")
            val mediaMetadata = post.optJSONObject("media_metadata")
            if (galleryData != null && mediaMetadata != null) {
                val items = galleryData.optJSONArray("items")
                val downloaded = mutableListOf<File>()
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val mediaId = items.getJSONObject(i).optString("media_id")
                        val meta = mediaMetadata.optJSONObject(mediaId) ?: continue
                        val source = meta.optJSONObject("s") ?: continue
                        val imgUrl = source.optString("u").ifBlank { source.optString("gif") }
                            .replace("&amp;", "&")
                        if (imgUrl.isNotBlank()) {
                            onProgress(
                                (i + 1).toFloat() / items.length().coerceAtLeast(1),
                                0L,
                                "Downloading photo ${i + 1}/${items.length()}"
                            )
                            val f = downloadDirectImage(imgUrl, jobDir, taskId, i, cookieHeader)
                            if (f != null) downloaded.add(f)
                        }
                    }
                }
                if (downloaded.isNotEmpty()) {
                    logBuilder.appendLine("Reddit gallery succeeded: ${downloaded.size} photos")
                    return ExtractedMedia(
                        mediaType = MediaType.PHOTO,
                        mediaFiles = downloaded,
                        thumbFile = downloaded.first(),
                        title = title,
                        platform = "Reddit",
                        durationMs = 0L,
                        fileSizeBytes = downloaded.sumOf { it.length() }
                    )
                }
            }

            // 2. Direct single image post (i.redd.it or direct image URL)
            val dest = post.optString("url_overridden_by_dest").replace("&amp;", "&")
            if (dest.isNotBlank() && UrlUtils.isDirectImageUrl(dest)) {
                val f = downloadDirectImage(dest, jobDir, taskId, 0, cookieHeader)
                if (f != null) {
                    logBuilder.appendLine("Reddit image succeeded")
                    return ExtractedMedia(
                        mediaType = MediaType.PHOTO,
                        mediaFiles = listOf(f),
                        thumbFile = f,
                        title = title,
                        platform = "Reddit",
                        durationMs = 0L,
                        fileSizeBytes = f.length()
                    )
                }
            }

            // 3. Direct Reddit video fallback URL if DASH mux failed
            val fallbackVideo = post.optJSONObject("secure_media")
                ?.optJSONObject("reddit_video")
                ?.optString("fallback_url")
                ?.replace("&amp;", "&")
            if (!fallbackVideo.isNullOrBlank()) {
                val v = downloadDirectVideo(fallbackVideo, jobDir, taskId, "Reddit", cookieHeader, onProgress)
                if (v != null) {
                    logBuilder.appendLine("Reddit fallback_url video succeeded")
                    return v.copy(title = title)
                }
            }
            null
        }.onFailure {
            logBuilder.appendLine("Reddit JSON fallback error: ${it.message}")
        }.getOrNull()
    }

    private fun tryInstagramFallback(
        url: String,
        jobDir: File,
        taskId: String,
        cookieHeader: String?,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        return runCatching {
            val cleanUrl = url.substringBefore('?').trimEnd('/') + "/"
            val html = httpGetString(cleanUrl, cookieHeader, browserUserAgent)
                ?: httpGetString("${cleanUrl}embed/captioned/", cookieHeader, browserUserAgent)
                ?: return null

            // Check for embedded video URL first
            val videoRegex = Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""")
            val videoUrl = videoRegex.find(html)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
            if (!videoUrl.isNullOrBlank()) {
                val v = downloadDirectVideo(videoUrl, jobDir, taskId, "Instagram", cookieHeader, onProgress)
                if (v != null) {
                    logBuilder.appendLine("Instagram fallback video_url succeeded")
                    return v
                }
            }

            // Extract full-resolution display_url entries for single photo or carousel slides
            val displayRegex = Regex(""""display_url"\s*:\s*"(https?:[^"]+)"""")
            val imageUrls = LinkedHashSet<String>()
            displayRegex.findAll(html).forEach { match ->
                val raw = match.groupValues[1].unescapeJsonUrl()
                if (raw.startsWith("http")) imageUrls.add(raw)
            }

            // Also check og:image if no display_url JSON was found
            if (imageUrls.isEmpty()) {
                val ogRegex = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""")
                ogRegex.find(html)?.groupValues?.getOrNull(1)
                    ?.replace("&amp;", "&")
                    ?.takeIf { it.startsWith("http") }
                    ?.let { imageUrls.add(it) }
            }

            if (imageUrls.isEmpty()) {
                logBuilder.appendLine("Instagram fallback found no media URLs (login/cookies may be required).")
                return null
            }

            val downloaded = mutableListOf<File>()
            imageUrls.take(20).forEachIndexed { idx, imgUrl ->
                onProgress((idx + 1).toFloat() / imageUrls.size.coerceAtLeast(1), 0L, "Downloading photo")
                val f = downloadDirectImage(imgUrl, jobDir, taskId, idx, cookieHeader)
                if (f != null) downloaded.add(f)
            }

            if (downloaded.isNotEmpty()) {
                logBuilder.appendLine("Instagram fallback downloaded ${downloaded.size} full-res image(s)")
                ExtractedMedia(
                    mediaType = MediaType.PHOTO,
                    mediaFiles = downloaded,
                    thumbFile = downloaded.first(),
                    title = "Instagram post",
                    platform = "Instagram",
                    durationMs = 0L,
                    fileSizeBytes = downloaded.sumOf { it.length() }
                )
            } else {
                null
            }
        }.onFailure {
            logBuilder.appendLine("Instagram fallback error: ${it.message}")
        }.getOrNull()
    }

    private fun downloadDirectVideo(
        urlStr: String,
        jobDir: File,
        taskId: String,
        platform: String,
        cookieHeader: String?,
        onProgress: (Float, Long, String) -> Unit
    ): ExtractedMedia? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", browserUserAgent)
                if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val total = conn.contentLengthLong
            val ext = UrlUtils.inferExtensionFromUrl(urlStr, "mp4")
            val outFile = File(jobDir, "$taskId.$ext")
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
            ExtractedMedia(
                mediaType = MediaType.VIDEO,
                mediaFiles = listOf(outFile),
                thumbFile = null,
                title = filenameTitleFromUrl(urlStr, "$platform clip"),
                platform = platform,
                durationMs = readDurationMs(outFile),
                fileSizeBytes = outFile.length()
            )
        }.getOrNull()
    }

    private fun downloadDirectImage(
        urlStr: String,
        jobDir: File,
        taskId: String,
        index: Int,
        cookieHeader: String?
    ): File? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", browserUserAgent)
                if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            val defaultExt = when {
                contentType.contains("png") -> "png"
                contentType.contains("webp") -> "webp"
                contentType.contains("gif") -> "gif"
                else -> "jpg"
            }
            val ext = UrlUtils.inferExtensionFromUrl(urlStr, defaultExt)
            val suffix = if (index == 0) "" else "_$index"
            val outFile = File(jobDir, "${taskId}${suffix}.$ext")
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            conn.disconnect()
            if (outFile.length() < 512L) {
                outFile.delete()
                null
            } else {
                outFile
            }
        }.getOrNull()
    }

    private fun httpGetString(urlStr: String, cookieHeader: String?, ua: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            text
        }.getOrNull()
    }

    private fun buildCookieHeaderForUrl(cookiesFile: File, url: String): String? {
        val host = runCatching { java.net.URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return null
        val pairs = mutableListOf<String>()
        runCatching {
            cookiesFile.forEachLine { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachLine
                val parts = trimmed.split('\t')
                if (parts.size >= 7) {
                    val domain = parts[0].trimStart('.').lowercase()
                    if (host == domain || host.endsWith(".$domain")) {
                        pairs.add("${parts[5]}=${parts[6]}")
                    }
                }
            }
        }
        return pairs.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun readTitleFromInfoJson(jsonFile: File?): String {
        if (jsonFile == null || !jsonFile.exists()) return ""
        return runCatching {
            val obj = JSONObject(jsonFile.readText())
            obj.optString("title").ifBlank { obj.optString("description").take(80) }.trim()
        }.getOrDefault("")
    }

    private fun filenameTitleFromUrl(urlStr: String, fallback: String): String {
        val rawName = urlStr.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
        return rawName.replace('_', ' ').replace('-', ' ').trim().ifBlank { fallback }.take(120)
    }

    private fun String.unescapeJsonUrl(): String =
        this.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&")

    private fun buildFriendlyErrorSummary(platform: String, raw: String?, hasCookies: Boolean): String {
        val msg = raw.orEmpty()
        return when {
            msg.contains("Your yt-dlp version", true) || msg.contains("older than", true) ->
                "yt-dlp outdated — tap Update Extractor (Nightly) in Settings"
            msg.contains("login", true) || msg.contains("cookies", true) || msg.contains("Sign in", true) ->
                if (hasCookies) "$platform rejected session cookies — re-login in Settings"
                else "$platform requires login — import cookies in Settings"
            msg.contains("429", true) || msg.contains("rate", true) ->
                "$platform rate-limited request — try again shortly"
            else -> raw?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(120)
                ?: "$platform download failed"
        }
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
                YoutubeDL.UpdateStatus.DONE -> "Updated to $version (nightly)"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Up to date ($version)"
                null -> "Checked ($version)"
            }
        }
    }

    override suspend fun resetBinariesAndUpdate(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseDir = File(context.applicationContext.noBackupFilesDir, YoutubeDL.baseName)
            val ytdlpDir = File(baseDir, "yt-dlp")
            runCatching { ytdlpDir.deleteRecursively() }
            // Reset stored version metadata so YoutubeDLUpdater always pulls a fresh nightly binary
            context.applicationContext
                .getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()

            ensureInitialized()
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context.applicationContext,
                YoutubeDL.UpdateChannel.NIGHTLY
            )
            val version = YoutubeDL.getInstance().versionName(context.applicationContext)
                ?: YoutubeDL.getInstance().version(context.applicationContext)
                ?: "nightly"
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Reset & updated to $version"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Fresh nightly installed ($version)"
                null -> "Binaries reset ($version)"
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
