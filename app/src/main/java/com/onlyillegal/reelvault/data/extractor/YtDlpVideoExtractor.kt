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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit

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

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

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
                logBuilder.appendLine("\n[Fallback] Reddit JSON API (OkHttp + FFmpeg + WebView bridge)")
                val redditMedia = tryRedditJsonFallback(url, jobDir, taskId, validCookies, onProgress, logBuilder)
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

    private suspend fun tryRedditJsonFallback(
        url: String,
        jobDir: File,
        taskId: String,
        cookiesFile: File?,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        fun log(msg: String) {
            synchronized(logBuilder) {
                logBuilder.appendLine("[Reddit] $msg")
            }
        }

        return runCatching {
            val cookiesText = cookiesFile?.takeIf { it.exists() && it.length() > 10L }
                ?.let { runCatching { it.readText() }.getOrNull() }
            val oldRedditCookieHeader = cookiesText?.let {
                RedditFallbackHelpers.buildCookieHeader(it, RedditFallbackHelpers.OLD_REDDIT_HOST)
            }
            log("Input URL: $url")
            log("UA: ${RedditFallbackHelpers.REDDIT_API_USER_AGENT}")
            log("Cookies for ${RedditFallbackHelpers.OLD_REDDIT_HOST}: ${RedditFallbackHelpers.summarizeCookieHeader(oldRedditCookieHeader)}")

            // 1. Resolve share/short links (/s/..., redd.it, reddit.app.link, v.redd.it)
            var resolvedUrl = url
            var shareResolutionBlocked = false
            if (RedditFallbackHelpers.isRedditShareLink(url)) {
                log("Detected share/short link — resolving redirects via OkHttp…")
                val resolved = resolveShareLinkWithOkHttp(url, cookiesText, ::log)
                resolvedUrl = resolved.finalUrl
                shareResolutionBlocked = resolved.blocked
                log("Share resolution result: $resolvedUrl (blocked=$shareResolutionBlocked)")
            }

            // 2. Canonicalize to old.reddit.com post URL + .json?raw_json=1
            val canonicalPostUrl = RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(resolvedUrl)
            val jsonUrl = RedditFallbackHelpers.toOldRedditJsonUrl(resolvedUrl)
            log("Canonical post URL: ${canonicalPostUrl ?: "(unresolved — using raw path)"}")
            log("JSON endpoint: $jsonUrl")

            // 3. Request old.reddit.com JSON via OkHttp (with custom Reddit API UA + cookies)
            var jsonBody: String? = null
            var needWebViewFallback = shareResolutionBlocked && canonicalPostUrl == null
            var webViewReason = if (needWebViewFallback) "share-link resolution blocked by WAF" else ""

            if (!needWebViewFallback) {
                val requestBuilder = Request.Builder()
                    .url(jsonUrl)
                    .header("User-Agent", RedditFallbackHelpers.REDDIT_API_USER_AGENT)
                    .header("Accept", "application/json")
                if (!oldRedditCookieHeader.isNullOrBlank()) {
                    requestBuilder.header("Cookie", oldRedditCookieHeader)
                }

                try {
                    httpClient.newCall(requestBuilder.build()).execute().use { resp ->
                        val code = resp.code
                        val contentType = resp.header("Content-Type")
                        val body = resp.body?.string().orEmpty()
                        log("OkHttp GET ${resp.request.url} -> HTTP $code (Content-Type=${contentType ?: "n/a"}, ${body.length} chars)")

                        if (code in 200..299 && RedditFallbackHelpers.isRedditJsonPayload(body)) {
                            jsonBody = body
                        } else {
                            val snippet = body.replace(Regex("""\s+"""), " ").take(350)
                            log("OkHttp JSON unusable (HTTP $code): $snippet")
                            if (RedditFallbackHelpers.shouldTriggerWebViewFallback(code, contentType, body)) {
                                needWebViewFallback = true
                                webViewReason = "OkHttp returned HTTP $code / non-JSON response"
                            }
                        }
                    }
                } catch (t: Throwable) {
                    log("OkHttp JSON request exception: ${t.javaClass.simpleName}: ${t.message}")
                    needWebViewFallback = true
                    webViewReason = "OkHttp exception: ${t.message}"
                }
            }

            // 4. Off-screen WebView JSON bridge fallback when OkHttp is blocked (403/429/WAF/HTML)
            if (jsonBody == null && needWebViewFallback) {
                val webViewTarget = canonicalPostUrl ?: resolvedUrl
                log("Triggering off-screen WebView JSON bridge ($webViewReason) -> $webViewTarget")
                val wvResult = RedditWebViewJsonFetcher.fetchPostJson(
                    context = context,
                    targetUrl = webViewTarget,
                    cookiesFile = cookiesFile,
                    log = ::log
                )
                if (!wvResult.jsonBody.isNullOrBlank() && RedditFallbackHelpers.isRedditJsonPayload(wvResult.jsonBody)) {
                    jsonBody = wvResult.jsonBody
                    log("WebView JSON bridge succeeded (${wvResult.jsonBody.length} chars from ${wvResult.fetchedUrl})")
                } else {
                    log("WebView JSON bridge failed: ${wvResult.error ?: "empty response"}")
                }
            }

            val payload = jsonBody ?: run {
                log("No Reddit JSON payload obtained from OkHttp or WebView bridge.")
                return null
            }

            // 5. Parse Reddit post object (with crosspost_parent_list[0] fallback)
            val primaryPost = extractRedditPostObject(payload) ?: run {
                val snippet = payload.replace(Regex("""\s+"""), " ").take(300)
                log("Failed to locate Reddit post object in JSON: $snippet")
                return null
            }
            val crosspost = primaryPost.optJSONArray("crosspost_parent_list")
                ?.takeIf { it.length() > 0 }
                ?.optJSONObject(0)
            val title = primaryPost.optString("title", "Reddit post").ifBlank { "Reddit post" }.take(120)
            log(
                "Parsed post: title=\"$title\" over_18=${primaryPost.optBoolean("over_18")} " +
                    "is_video=${primaryPost.optBoolean("is_video")} is_gallery=${primaryPost.optBoolean("is_gallery")} " +
                    "has_crosspost=${crosspost != null}"
            )

            // 6. Try video (secure_media.reddit_video / media.reddit_video) + audio probe + FFmpeg mux
            val videoCandidates = listOfNotNull(primaryPost, crosspost)
            for (postObj in videoCandidates) {
                val redditVideo = postObj.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                    ?: postObj.optJSONObject("media")?.optJSONObject("reddit_video")
                    ?: continue
                val fallbackVideoUrl = redditVideo.optString("fallback_url")
                    .let(RedditFallbackHelpers::unescapeHtmlAndJson)
                    .trim()
                if (fallbackVideoUrl.isBlank()) continue

                val isGif = redditVideo.optBoolean("is_gif", false)
                log("Found reddit_video: is_gif=$isGif url=$fallbackVideoUrl")
                val rawVideoFile = File(jobDir, "${taskId}_raw_video.mp4")
                val videoOk = okHttpDownloadToFile(
                    urlStr = fallbackVideoUrl,
                    outFile = rawVideoFile,
                    cookiesText = cookiesText,
                    userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                    minBytes = 1024L,
                    log = ::log
                ) { pct, eta, line ->
                    onProgress((pct * 0.8f).coerceIn(0f, 0.8f), eta, line)
                }
                if (!videoOk) {
                    log("Failed to download fallback_url video stream: $fallbackVideoUrl")
                    continue
                }

                // Probe and download DASH/CMAF audio stream (skipping only if marked silent GIF)
                var rawAudioFile: File? = null
                if (!isGif) {
                    val audioCandidates = RedditFallbackHelpers.buildRedditAudioCandidateUrls(fallbackVideoUrl)
                    log("Probing ${audioCandidates.size} audio candidate(s)…")
                    for (audioUrl in audioCandidates) {
                        val candidateFile = File(jobDir, "${taskId}_raw_audio.mp4")
                        val audioOk = okHttpDownloadToFile(
                            urlStr = audioUrl,
                            outFile = candidateFile,
                            cookiesText = cookiesText,
                            userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                            minBytes = 512L,
                            log = ::log,
                            onProgress = null
                        )
                        if (audioOk) {
                            rawAudioFile = candidateFile
                            log("Matched audio stream: $audioUrl (${candidateFile.length()} B)")
                            break
                        } else {
                            candidateFile.delete()
                        }
                    }
                    if (rawAudioFile == null) {
                        log("No audio stream found across candidates — post may be silent")
                    }
                } else {
                    log("Video marked is_gif=true — skipping audio probe")
                }

                val finalVideoFile = if (rawAudioFile != null) {
                    onProgress(0.88f, 0L, "Muxing audio")
                    val muxedFile = File(jobDir, "$taskId.mp4")
                    val muxOk = muxVideoAndAudioWithFfmpeg(rawVideoFile, rawAudioFile, muxedFile, ::log)
                    if (muxOk && muxedFile.exists() && muxedFile.length() > 1024L) {
                        rawVideoFile.delete()
                        rawAudioFile.delete()
                        log("Mux succeeded: ${muxedFile.name} (${muxedFile.length()} B)")
                        muxedFile
                    } else {
                        muxedFile.delete()
                        rawAudioFile.delete()
                        log("Mux failed — returning video-only stream (${rawVideoFile.length()} B)")
                        rawVideoFile
                    }
                } else {
                    rawVideoFile
                }

                onProgress(1f, 0L, "Done")
                return ExtractedMedia(
                    mediaType = MediaType.VIDEO,
                    mediaFiles = listOf(finalVideoFile),
                    thumbFile = null,
                    title = title,
                    platform = "Reddit",
                    durationMs = readDurationMs(finalVideoFile),
                    fileSizeBytes = finalVideoFile.length()
                )
            }

            // 7. Multi-photo Reddit gallery (is_gallery / gallery_data + media_metadata)
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val mediaMetadata = postObj.optJSONObject("media_metadata") ?: continue
                val galleryData = postObj.optJSONObject("gallery_data")
                val galleryUrls = mutableListOf<String>()

                val items = galleryData?.optJSONArray("items")
                if (items != null && items.length() > 0) {
                    for (i in 0 until items.length()) {
                        val mediaId = items.optJSONObject(i)?.optString("media_id").orEmpty()
                        if (mediaId.isBlank()) continue
                        extractFullResGalleryUrl(mediaMetadata.optJSONObject(mediaId))?.let {
                            galleryUrls.add(it)
                        }
                    }
                } else if (postObj.optBoolean("is_gallery", false)) {
                    val keys = mediaMetadata.keys()
                    while (keys.hasNext()) {
                        val mediaId = keys.next()
                        extractFullResGalleryUrl(mediaMetadata.optJSONObject(mediaId))?.let {
                            galleryUrls.add(it)
                        }
                    }
                }

                if (galleryUrls.isNotEmpty()) {
                    log("Found gallery with ${galleryUrls.size} full-res image(s)")
                    val downloaded = mutableListOf<File>()
                    galleryUrls.forEachIndexed { idx, imgUrl ->
                        onProgress(
                            (idx + 1).toFloat() / galleryUrls.size.coerceAtLeast(1),
                            0L,
                            "Downloading photo ${idx + 1}/${galleryUrls.size}"
                        )
                        val f = okHttpDownloadImage(
                            urlStr = imgUrl,
                            jobDir = jobDir,
                            taskId = taskId,
                            index = idx,
                            cookiesText = cookiesText,
                            userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                            log = ::log
                        )
                        if (f != null) downloaded.add(f)
                    }
                    if (downloaded.isNotEmpty()) {
                        log("Gallery download succeeded: ${downloaded.size}/${galleryUrls.size} photos")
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
            }

            // 8. Direct single image post (url_overridden_by_dest or url)
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val dest = postObj.optString("url_overridden_by_dest")
                    .ifBlank { postObj.optString("url") }
                    .let(RedditFallbackHelpers::unescapeHtmlAndJson)
                    .trim()
                if (dest.isBlank()) continue
                val destHost = runCatching { URI(dest).host?.lowercase().orEmpty() }.getOrDefault("")
                if (UrlUtils.isDirectImageUrl(dest) || destHost == "i.redd.it") {
                    log("Found single image URL: $dest")
                    onProgress(0.3f, 0L, "Downloading photo")
                    val f = okHttpDownloadImage(
                        urlStr = dest,
                        jobDir = jobDir,
                        taskId = taskId,
                        index = 0,
                        cookiesText = cookiesText,
                        userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                        log = ::log
                    )
                    if (f != null) {
                        log("Single image download succeeded: ${f.name} (${f.length()} B)")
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
            }

            log("Post JSON parsed cleanly, but no downloadable video, gallery, or direct image was found.")
            null
        }.onFailure {
            log("Unhandled error: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    private data class ShareResolveResult(
        val finalUrl: String,
        val blocked: Boolean
    )

    private fun resolveShareLinkWithOkHttp(
        startUrl: String,
        cookiesText: String?,
        log: (String) -> Unit
    ): ShareResolveResult {
        var current = startUrl
        repeat(8) { hop ->
            val host = runCatching { URI(current).host?.lowercase().orEmpty() }.getOrDefault("")
            val cookieHeader = cookiesText?.let { RedditFallbackHelpers.buildCookieHeader(it, host) }
            val req = Request.Builder()
                .url(current)
                .header("User-Agent", RedditFallbackHelpers.REDDIT_API_USER_AGENT)
                .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                .apply {
                    if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                }
                .build()
            val nextInfo = try {
                noRedirectClient.newCall(req).execute().use { resp ->
                    val location = resp.header("Location")
                    log("Share hop ${hop + 1}: HTTP ${resp.code} $current -> Location=${location ?: "none"}")
                    when {
                        resp.code in 300..399 && !location.isNullOrBlank() -> {
                            val resolved = runCatching { URI(current).resolve(location).toString() }
                                .getOrDefault(location)
                            Triple(resolved, false, true)
                        }
                        resp.code == 403 || resp.code == 429 || resp.code == 503 || resp.code == 451 -> {
                            Triple(current, true, false)
                        }
                        else -> Triple(current, false, false)
                    }
                }
            } catch (t: Throwable) {
                log("Share hop ${hop + 1} exception on $current: ${t.javaClass.simpleName}: ${t.message}")
                return ShareResolveResult(current, blocked = true)
            }

            current = nextInfo.first
            if (nextInfo.second) {
                return ShareResolveResult(current, blocked = true)
            }
            if (!nextInfo.third) {
                return ShareResolveResult(current, blocked = false)
            }
            if (RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(current) != null) {
                return ShareResolveResult(current, blocked = false)
            }
        }
        return ShareResolveResult(current, blocked = false)
    }

    private fun extractRedditPostObject(payload: String): JSONObject? {
        val trimmed = payload.trimStart()
        return runCatching {
            if (trimmed.startsWith('[')) {
                val arr = JSONArray(trimmed)
                arr.optJSONObject(0)
                    ?.optJSONObject("data")
                    ?.optJSONArray("children")
                    ?.optJSONObject(0)
                    ?.optJSONObject("data")
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONObject("data")
                    ?.optJSONArray("children")
                    ?.optJSONObject(0)
                    ?.optJSONObject("data")
                    ?: obj
            }
        }.getOrNull()
    }

    private fun extractFullResGalleryUrl(meta: JSONObject?): String? {
        if (meta == null) return null
        val source = meta.optJSONObject("s") ?: return null
        val raw = source.optString("u")
            .ifBlank { source.optString("gif") }
            .ifBlank { source.optString("mp4") }
        return raw.takeIf { it.isNotBlank() }?.let(RedditFallbackHelpers::unescapeHtmlAndJson)
    }

    private fun okHttpDownloadToFile(
        urlStr: String,
        outFile: File,
        cookiesText: String?,
        userAgent: String,
        minBytes: Long,
        log: (String) -> Unit,
        onProgress: ((Float, Long, String) -> Unit)?
    ): Boolean {
        return runCatching {
            val host = runCatching { URI(urlStr).host?.lowercase().orEmpty() }.getOrDefault("")
            val cookieHeader = cookiesText?.let { RedditFallbackHelpers.buildCookieHeader(it, host) }
            val req = Request.Builder()
                .url(urlStr)
                .header("User-Agent", userAgent)
                .apply {
                    if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val contentType = resp.header("Content-Type")
                if (!resp.isSuccessful) {
                    log("GET $urlStr -> HTTP ${resp.code} (Content-Type=${contentType ?: "n/a"})")
                    return false
                }
                val body = resp.body ?: run {
                    log("GET $urlStr -> empty body")
                    return false
                }
                val total = body.contentLength()
                var downloaded = 0L
                val startedAt = System.currentTimeMillis()
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                            downloaded += read
                            if (onProgress != null && total > 0L) {
                                val pct = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                                val speed = downloaded / elapsedSec
                                val eta = if (speed > 0) ((total - downloaded) / speed).toLong() else 0L
                                onProgress(pct, eta, "Downloading")
                            }
                        }
                    }
                }
                log("GET $urlStr -> HTTP ${resp.code} ($downloaded B, Content-Type=${contentType ?: "n/a"})")
                if (outFile.length() < minBytes) {
                    outFile.delete()
                    false
                } else {
                    true
                }
            }
        }.onFailure {
            outFile.delete()
            log("Download error $urlStr: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(false)
    }

    private fun okHttpDownloadImage(
        urlStr: String,
        jobDir: File,
        taskId: String,
        index: Int,
        cookiesText: String?,
        userAgent: String,
        log: (String) -> Unit
    ): File? {
        return runCatching {
            val host = runCatching { URI(urlStr).host?.lowercase().orEmpty() }.getOrDefault("")
            val cookieHeader = cookiesText?.let { RedditFallbackHelpers.buildCookieHeader(it, host) }
            val req = Request.Builder()
                .url(urlStr)
                .header("User-Agent", userAgent)
                .apply {
                    if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (!resp.isSuccessful) {
                    log("Image GET $urlStr -> HTTP ${resp.code} (Content-Type=$contentType)")
                    return null
                }
                val defaultExt = when {
                    contentType.contains("png") -> "png"
                    contentType.contains("webp") -> "webp"
                    contentType.contains("gif") -> "gif"
                    contentType.contains("heic") -> "heic"
                    else -> "jpg"
                }
                val ext = UrlUtils.inferExtensionFromUrl(urlStr, defaultExt)
                val suffix = if (index == 0) "" else "_$index"
                val outFile = File(jobDir, "${taskId}${suffix}.$ext")
                val body = resp.body ?: return null
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                log("Image GET $urlStr -> HTTP ${resp.code} (${outFile.length()} B, ext=$ext)")
                if (outFile.length() < 512L) {
                    outFile.delete()
                    null
                } else {
                    outFile
                }
            }
        }.onFailure {
            log("Image download error $urlStr: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    private suspend fun muxVideoAndAudioWithFfmpeg(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        log: (String) -> Unit
    ): Boolean {
        runCatching { ensureInitialized() }
        val appContext = context.applicationContext
        val ffmpegBin = File(appContext.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBin.exists()) {
            log("FFmpeg binary missing at ${ffmpegBin.absolutePath}")
            return false
        }
        val baseDir = File(appContext.noBackupFilesDir, YoutubeDL.baseName)
        val packagesDir = File(baseDir, "packages")
        val ldLibPath = listOf(
            File(packagesDir, "ffmpeg/usr/lib").absolutePath,
            File(packagesDir, "python/usr/lib").absolutePath
        ).joinToString(":")

        val copyCmd = listOf(
            ffmpegBin.absolutePath, "-y",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-c", "copy",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        if (runFfmpegProcess(copyCmd, ldLibPath, appContext.cacheDir.absolutePath, "stream-copy", log)) {
            return true
        }

        // Fallback if container/codec rejects stream copy (re-encode audio to AAC only, keep video untouched)
        outputFile.delete()
        val aacCmd = listOf(
            ffmpegBin.absolutePath, "-y",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-c:v", "copy",
            "-c:a", "aac",
            "-b:a", "192k",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        return runFfmpegProcess(aacCmd, ldLibPath, appContext.cacheDir.absolutePath, "copy-video+aac", log)
    }

    private fun runFfmpegProcess(
        command: List<String>,
        ldLibraryPath: String,
        tmpDir: String,
        label: String,
        log: (String) -> Unit
    ): Boolean {
        return runCatching {
            log("FFmpeg ($label): ${command.drop(1).joinToString(" ")}")
            val pb = ProcessBuilder(command).apply {
                redirectErrorStream(true)
                environment()["LD_LIBRARY_PATH"] = ldLibraryPath
                environment()["TMPDIR"] = tmpDir
            }
            val process = pb.start()
            val outputBuf = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (outputBuf.length < 4000) {
                                outputBuf.appendLine(line)
                            }
                        }
                    }
                }
            }.apply { start() }

            val finished = process.waitFor(90, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(1000)
                log("FFmpeg ($label) timed out after 90s")
                return false
            }
            readerThread.join(2000)
            val exitCode = process.exitValue()
            val tail = outputBuf.toString().trim().takeLast(600)
            log("FFmpeg ($label) exited with code=$exitCode${if (tail.isNotBlank()) " | output: $tail" else ""}")
            exitCode == 0
        }.onFailure {
            log("FFmpeg ($label) exception: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(false)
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
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return null
        val text = runCatching { cookiesFile.readText() }.getOrNull() ?: return null
        return RedditFallbackHelpers.buildCookieHeader(text, host)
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

    private fun String.unescapeJsonUrl(): String = RedditFallbackHelpers.unescapeHtmlAndJson(this)

    private fun buildFriendlyErrorSummary(platform: String, raw: String?, hasCookies: Boolean): String {
        val msg = raw.orEmpty()
        return when {
            msg.contains("Your yt-dlp version", true) || msg.contains("older than", true) ->
                "yt-dlp outdated — tap Update Extractor (Nightly) in Settings"
            msg.contains("unable to access the Reddit API", true) || msg.contains("blocked by network security", true) ->
                if (hasCookies) "Reddit blocked API/IP — check log & re-login in Settings"
                else "Reddit blocked API/IP — sign in via Session Login in Settings"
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
