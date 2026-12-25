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
    private val audioExts = setOf("m4a", "mp3", "aac", "ogg", "opus", "flac", "wav", "weba")
    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
    private val browserUserAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val instagramAppUserAgent =
        "Instagram 312.0.0.34.111 Android (33/13; 420dpi; 1080x2400; Google/google; Pixel 7; panther; panther; en_US; 552503421)"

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
        referer: String?,
        userAgent: String?,
        cookieHeaderOverride: String?,
        audioOnly: Boolean,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): Result<ExtractedMedia> = withContext(Dispatchers.IO) {
        val logBuilder = StringBuilder()
        val platform = UrlUtils.inferPlatform(url)
        val jobDir = File(tempDir, taskId).apply {
            deleteRecursively()
            mkdirs()
        }

        val validCookies = cookiesFile?.takeIf { it.exists() && it.length() > 10L }
        val cleanCookieOverride = cookieHeaderOverride?.takeIf { it.isNotBlank() }
        val cookieHeader = cleanCookieOverride ?: validCookies?.let { buildCookieHeaderForUrl(it, url) }

        logBuilder.appendLine("=== ReelVault Download Log ===")
        logBuilder.appendLine("Platform: $platform")
        logBuilder.appendLine("Mode: ${if (audioOnly) "AUDIO_ONLY" else "MEDIA"}")
        logBuilder.appendLine("URL: $url")
        logBuilder.appendLine(
            "Cookies: ${
                when {
                    cleanCookieOverride != null -> "browser-header override"
                    validCookies != null -> "present (${validCookies.length()} B)"
                    else -> "none"
                }
            }"
        )
        if (!referer.isNullOrBlank()) logBuilder.appendLine("Referer: $referer")
        if (!userAgent.isNullOrBlank()) logBuilder.appendLine("User-Agent override: present")

        runCatching {
            // 0. Audio-only extraction path (Music vault or direct audio URL)
            if (audioOnly || UrlUtils.isDirectAudioUrl(url)) {
                if (UrlUtils.isDirectAudioUrl(url)) {
                    logBuilder.appendLine("[Strategy] Direct audio download via OkHttp")
                    val direct = downloadDirectAudio(
                        urlStr = url,
                        jobDir = jobDir,
                        taskId = taskId,
                        platform = platform,
                        cookieHeader = cookieHeader,
                        referer = referer,
                        userAgent = userAgent,
                        onProgress = onProgress,
                        logBuilder = logBuilder
                    )
                    if (direct != null) return@runCatching direct
                }

                ensureInitialized()
                onProgress(0f, 0L, "Extracting audio")
                logBuilder.appendLine("yt-dlp version: ${currentVersion() ?: "unknown"}")

                val masterCookieSnapshot = validCookies?.let { runCatching { it.readText() }.getOrNull() }
                var lastAudioErr: Throwable? = null
                val audioStrategies = listOf(true, false) // true = convert to m4a, false = keep original container
                for ((idx, convertToM4a) in audioStrategies.withIndex()) {
                    jobDir.listFiles()?.forEach { it.deleteRecursively() }
                    logBuilder.appendLine("\n[Audio Attempt ${idx + 1}/${audioStrategies.size}] convertToM4a=$convertToM4a")

                    val tempCookieCopy = if (UrlUtils.isRedditUrl(url)) {
                        File(jobDir, "cookies_copy_${taskId}.txt").apply {
                            writeText(RedditFallbackHelpers.ensureOver18InNetscapeCookies(masterCookieSnapshot))
                        }
                    } else if (masterCookieSnapshot != null) {
                        File(jobDir, "cookies_copy_${taskId}.txt").apply { writeText(masterCookieSnapshot) }
                    } else {
                        null
                    }

                    try {
                        val audioResult = executeYtDlpAudioAttempt(
                            url = url,
                            taskId = taskId,
                            jobDir = jobDir,
                            platform = platform,
                            cookiesFile = tempCookieCopy,
                            referer = referer,
                            userAgent = userAgent,
                            cookieHeader = if (tempCookieCopy == null) cleanCookieOverride else null,
                            convertToM4a = convertToM4a,
                            onProgress = onProgress,
                            logBuilder = logBuilder
                        )
                        if (audioResult != null) return@runCatching audioResult
                    } catch (e: Throwable) {
                        lastAudioErr = e
                        logBuilder.appendLine("ERROR: ${e.message ?: e.javaClass.simpleName}")
                    } finally {
                        tempCookieCopy?.delete()
                    }
                }

                val summary = buildFriendlyErrorSummary(platform, lastAudioErr?.message, validCookies != null)
                throw ExtractorException(summary, logBuilder.toString())
            }

            // 1. Direct Image fast path (zero compression, untouched original bytes)
            if (UrlUtils.isDirectImageUrl(url)) {
                logBuilder.appendLine("[Strategy] Direct image download")
                val out = downloadDirectImage(url, jobDir, taskId, 0, cookieHeader, referer, userAgent)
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
                val out = downloadDirectVideo(url, jobDir, taskId, platform, cookieHeader, referer, userAgent, onProgress)
                if (out != null) return@runCatching out
            }

            // 3. Primary yt-dlp execution (with platform-specific strategy & fallbacks)
            ensureInitialized()
            onProgress(0f, 0L, "Extracting")
            logBuilder.appendLine("yt-dlp version: ${currentVersion() ?: "unknown"}")

            val attempts = buildYtDlpAttempts(url)
            var lastError: Throwable? = null

            val masterCookieSnapshot = validCookies?.let { runCatching { it.readText() }.getOrNull() }
            var noVideoFormatsDetected = false

            for ((idx, extraArgs) in attempts.withIndex()) {
                // Clean any partial debris from previous failed attempt
                jobDir.listFiles()?.forEach { it.deleteRecursively() }
                logBuilder.appendLine("\n[Attempt ${idx + 1}/${attempts.size}] extraArgs=$extraArgs")

                // NEVER pass master cookies.txt directly to yt-dlp (prevents session cookie corruption)
                val tempCookieCopy = if (UrlUtils.isRedditUrl(url)) {
                    File(jobDir, "cookies_copy_${taskId}.txt").apply {
                        writeText(RedditFallbackHelpers.ensureOver18InNetscapeCookies(masterCookieSnapshot))
                    }
                } else if (masterCookieSnapshot != null) {
                    File(jobDir, "cookies_copy_${taskId}.txt").apply { writeText(masterCookieSnapshot) }
                } else {
                    null
                }

                try {
                    val result = executeYtDlpAttempt(
                        url = url,
                        taskId = taskId,
                        jobDir = jobDir,
                        platform = platform,
                        cookiesFile = tempCookieCopy,
                        extraArgs = extraArgs,
                        referer = referer,
                        userAgent = userAgent,
                        cookieHeader = cleanCookieOverride,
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
                    if (msg.contains("No video formats found", ignoreCase = true) ||
                        msg.contains("There is no video in this post", ignoreCase = true)
                    ) {
                        noVideoFormatsDetected = true
                        logBuilder.appendLine("Detected image/carousel post — jumping directly to photo extractor.")
                        break
                    }
                    if (msg.contains("WARNING: Your yt-dlp version", ignoreCase = true) ||
                        msg.contains("is older than", ignoreCase = true)
                    ) {
                        logBuilder.appendLine(
                            "HINT: yt-dlp is outdated. Open Settings -> Update Extractor (Nightly) and retry."
                        )
                    }
                } finally {
                    runCatching { tempCookieCopy?.delete() }
                }
            }

            // 4. Platform-specific photo / gallery / carousel fallbacks (full original resolution)
            if (UrlUtils.isRedditUrl(url)) {
                logBuilder.appendLine("\n[Fallback] Reddit JSON API (OkHttp + FFmpeg + WebView bridge)")
                val redditCookieCopy = File(jobDir, "reddit_cookies_${taskId}.txt").apply {
                    writeText(RedditFallbackHelpers.ensureOver18InNetscapeCookies(masterCookieSnapshot))
                }
                val redditMedia = try {
                    tryRedditJsonFallback(url, jobDir, taskId, redditCookieCopy, onProgress, logBuilder)
                } finally {
                    runCatching { redditCookieCopy.delete() }
                }
                if (redditMedia != null) return@runCatching redditMedia
            }

            if (RedditFallbackHelpers.isRedgifsUrl(url)) {
                logBuilder.appendLine("\n[Fallback] Redgifs v2 API (OkHttp)")
                val redgifsMedia = tryDownloadRedgifs(
                    redgifsUrl = url,
                    jobDir = jobDir,
                    taskId = taskId,
                    title = filenameTitleFromUrl(url, "Redgifs video"),
                    platform = platform,
                    allowYtDlpFallback = false,
                    onProgress = onProgress,
                    log = { msg -> synchronized(logBuilder) { logBuilder.appendLine("[Redgifs] $msg") } },
                    logBuilder = logBuilder
                )
                if (redgifsMedia != null) return@runCatching redgifsMedia
            }

            var igFailureReason: String? = null
            if (UrlUtils.isInstagramUrl(url) || noVideoFormatsDetected) {
                logBuilder.appendLine("\n[Fallback] Native OkHttp Instagram photo & carousel extractor")
                val igResult = tryInstagramFallback(
                    url = url,
                    jobDir = jobDir,
                    taskId = taskId,
                    cookieText = masterCookieSnapshot,
                    onProgress = onProgress,
                    logBuilder = logBuilder
                )
                if (igResult.media != null) return@runCatching igResult.media
                igFailureReason = igResult.failureReason
            }

            // All strategies failed — surface concise message + FULL copyable log
            jobDir.deleteRecursively()
            val summary = if (noVideoFormatsDetected && !igFailureReason.isNullOrBlank()) {
                igFailureReason
            } else {
                buildFriendlyErrorSummary(platform, lastError?.message, validCookies != null)
            }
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
        referer: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        val isInstagram = UrlUtils.isInstagramUrl(url)
        val request = YoutubeDLRequest(url).apply {
            // Strictly highest original video + audio streams (no compression or downscaling)
            addOption("-f", "bestvideo+bestaudio/best")
            addOption("--merge-output-format", "mp4")
            addOption("--postprocessor-args", "Merger+ffmpeg_o:-movflags +faststart")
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
            if (!referer.isNullOrBlank()) {
                addOption("--referer", referer)
            }
            if (!userAgent.isNullOrBlank() && extraArgs.none { it.first == "--user-agent" }) {
                addOption("--user-agent", userAgent)
            }
            if (!cookieHeader.isNullOrBlank()) {
                addOption("--add-header", "Cookie: $cookieHeader")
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
            val oldRedditCookieHeader = RedditFallbackHelpers.buildRedditCookieHeader(
                cookiesText,
                RedditFallbackHelpers.OLD_REDDIT_HOST
            )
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
                    .header("Cookie", oldRedditCookieHeader)

                try {
                    httpClient.newCall(requestBuilder.build()).execute().use { resp ->
                        val code = resp.code
                        val contentType = resp.header("Content-Type")
                        val body = resp.body?.string().orEmpty()
                        val redirectedFrom = resp.priorResponse?.request?.url
                        val redirectNote = if (redirectedFrom != null) " (redirected from $redirectedFrom)" else ""
                        log("OkHttp GET ${resp.request.url}$redirectNote -> HTTP $code (Content-Type=${contentType ?: "n/a"}, ${body.length} chars)")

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
                val media = downloadRedditVideoStream(
                    redditVideo = redditVideo,
                    sourceLabel = "reddit_video",
                    jobDir = jobDir,
                    taskId = taskId,
                    title = title,
                    cookiesText = cookiesText,
                    onProgress = onProgress,
                    log = ::log
                )
                if (media != null) return media
            }

            // 7. Multi-photo Reddit gallery (is_gallery / gallery_data + media_metadata)
            //    Single AnimatedImage media_metadata entries (s.mp4 / s.gif) are deferred to step 9b below.
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val mediaMetadata = postObj.optJSONObject("media_metadata") ?: continue
                val galleryData = postObj.optJSONObject("gallery_data")
                val galleryUrls = mutableListOf<String>()

                val items = galleryData?.optJSONArray("items")
                val totalEntries = items?.length() ?: mediaMetadata.length()
                if (totalEntries == 1) {
                    val onlyId = items?.optJSONObject(0)?.optString("media_id").orEmpty()
                        .ifBlank { mediaMetadata.keys().takeIf { it.hasNext() }?.next().orEmpty() }
                    val onlySource = mediaMetadata.optJSONObject(onlyId)?.optJSONObject("s")
                    if (onlySource != null &&
                        (onlySource.optString("mp4").isNotBlank() || onlySource.optString("gif").isNotBlank())
                    ) {
                        continue
                    }
                }

                if (items != null && items.length() > 0) {
                    for (i in 0 until items.length()) {
                        val mediaId = items.optJSONObject(i)?.optString("media_id").orEmpty()
                        if (mediaId.isBlank()) continue
                        extractFullResGalleryUrl(mediaMetadata.optJSONObject(mediaId))?.let {
                            galleryUrls.add(it)
                        }
                    }
                } else if (mediaMetadata.length() > 0) {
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

            // 8. Redgifs link extraction (url_overridden_by_dest, url, secure_media.oembed.url)
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val redgifsCandidate = RedditFallbackHelpers.findRedgifsUrl(
                    postObj.optString("url_overridden_by_dest"),
                    postObj.optString("url"),
                    postObj.optJSONObject("secure_media")?.optJSONObject("oembed")?.optString("url"),
                    postObj.optJSONObject("media")?.optJSONObject("oembed")?.optString("url")
                )
                if (redgifsCandidate != null) {
                    log("Found Redgifs URL in post: $redgifsCandidate")
                    val redgifsMedia = tryDownloadRedgifs(
                        redgifsUrl = redgifsCandidate,
                        jobDir = jobDir,
                        taskId = taskId,
                        title = title,
                        platform = "Reddit",
                        allowYtDlpFallback = true,
                        onProgress = onProgress,
                        log = ::log,
                        logBuilder = logBuilder
                    )
                    if (redgifsMedia != null) return redgifsMedia
                }
            }

            // 9. Reddit preview video fallback (preview.reddit_video_preview.fallback_url)
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val previewVideo = postObj.optJSONObject("preview")
                    ?.optJSONObject("reddit_video_preview")
                    ?: continue
                val media = downloadRedditVideoStream(
                    redditVideo = previewVideo,
                    sourceLabel = "preview.reddit_video_preview",
                    jobDir = jobDir,
                    taskId = taskId,
                    title = title,
                    cookiesText = cookiesText,
                    onProgress = onProgress,
                    log = ::log
                )
                if (media != null) return media
            }

            // 9b. Animated GIF / MP4 inside media_metadata (s.mp4 -> VIDEO, s.gif -> raw GIF bytes)
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val mediaMetadata = postObj.optJSONObject("media_metadata") ?: continue
                val keys = mediaMetadata.keys()
                while (keys.hasNext()) {
                    val mediaId = keys.next()
                    val source = mediaMetadata.optJSONObject(mediaId)?.optJSONObject("s") ?: continue
                    val mp4Url = source.optString("mp4")
                        .let(RedditFallbackHelpers::unescapeHtmlAndJson)
                        .trim()
                    if (mp4Url.startsWith("http")) {
                        log("Found animated media_metadata s.mp4: $mp4Url")
                        val outFile = File(jobDir, "${taskId}_anim.mp4")
                        val ok = okHttpDownloadToFile(
                            urlStr = mp4Url,
                            outFile = outFile,
                            cookiesText = cookiesText,
                            userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                            minBytes = 1024L,
                            log = ::log
                        ) { pct, eta, line -> onProgress(pct, eta, line) }
                        if (ok && outFile.exists() && outFile.length() > 1024L) {
                            onProgress(1f, 0L, "Done")
                            return ExtractedMedia(
                                mediaType = MediaType.VIDEO,
                                mediaFiles = listOf(outFile),
                                thumbFile = null,
                                title = title,
                                platform = "Reddit",
                                durationMs = readDurationMs(outFile),
                                fileSizeBytes = outFile.length()
                            )
                        }
                    }

                    val gifUrl = source.optString("gif")
                        .let(RedditFallbackHelpers::unescapeHtmlAndJson)
                        .trim()
                    if (gifUrl.startsWith("http")) {
                        log("Found animated media_metadata s.gif: $gifUrl")
                        onProgress(0.3f, 0L, "Downloading GIF")
                        val f = okHttpDownloadImage(
                            urlStr = gifUrl,
                            jobDir = jobDir,
                            taskId = taskId,
                            index = 0,
                            cookiesText = cookiesText,
                            userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                            log = ::log
                        )
                        if (f != null) {
                            log("Animated GIF download succeeded: ${f.name} (${f.length()} B)")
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
            }

            // 9c. Direct .gifv (converted to .mp4 as VIDEO) or .gif (raw animated bytes) in url_overridden_by_dest
            for (postObj in listOfNotNull(primaryPost, crosspost)) {
                val dest = postObj.optString("url_overridden_by_dest")
                    .ifBlank { postObj.optString("url") }
                    .let(RedditFallbackHelpers::unescapeHtmlAndJson)
                    .trim()
                if (dest.isBlank()) continue
                val cleanDest = dest.substringBefore('#').substringBefore('?')
                if (cleanDest.endsWith(".gifv", ignoreCase = true)) {
                    val mp4Url = cleanDest.dropLast(5) + ".mp4"
                    log("Converted .gifv -> .mp4: $mp4Url")
                    val outFile = File(jobDir, "${taskId}_gifv.mp4")
                    val ok = okHttpDownloadToFile(
                        urlStr = mp4Url,
                        outFile = outFile,
                        cookiesText = cookiesText,
                        userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
                        minBytes = 1024L,
                        log = ::log
                    ) { pct, eta, line -> onProgress(pct, eta, line) }
                    if (ok && outFile.exists() && outFile.length() > 1024L) {
                        onProgress(1f, 0L, "Done")
                        return ExtractedMedia(
                            mediaType = MediaType.VIDEO,
                            mediaFiles = listOf(outFile),
                            thumbFile = null,
                            title = title,
                            platform = "Reddit",
                            durationMs = readDurationMs(outFile),
                            fileSizeBytes = outFile.length()
                        )
                    }
                } else if (cleanDest.endsWith(".gif", ignoreCase = true)) {
                    log("Found direct .gif URL: $dest")
                    onProgress(0.3f, 0L, "Downloading GIF")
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
                        log("Direct GIF download succeeded: ${f.name} (${f.length()} B)")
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

            // 10. Direct single image post (url_overridden_by_dest or url)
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

    private suspend fun downloadRedditVideoStream(
        redditVideo: JSONObject,
        sourceLabel: String,
        jobDir: File,
        taskId: String,
        title: String,
        cookiesText: String?,
        onProgress: (Float, Long, String) -> Unit,
        log: (String) -> Unit
    ): ExtractedMedia? {
        val fallbackVideoUrl = redditVideo.optString("fallback_url")
            .let(RedditFallbackHelpers::unescapeHtmlAndJson)
            .trim()
        if (fallbackVideoUrl.isBlank()) return null

        val isGif = redditVideo.optBoolean("is_gif", false)
        log("Found $sourceLabel: is_gif=$isGif url=$fallbackVideoUrl")
        val rawVideoFile = File(jobDir, "${taskId}_raw_video.mp4")
        val videoOk = okHttpDownloadToFile(
            urlStr = fallbackVideoUrl,
            outFile = rawVideoFile,
            cookiesText = cookiesText,
            userAgent = RedditFallbackHelpers.REDDIT_API_USER_AGENT,
            minBytes = 1024L,
            log = log
        ) { pct, eta, line ->
            onProgress((pct * 0.8f).coerceIn(0f, 0.8f), eta, line)
        }
        if (!videoOk) {
            log("Failed to download $sourceLabel fallback_url video stream: $fallbackVideoUrl")
            return null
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
                    log = log,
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
            val muxOk = muxVideoAndAudioWithFfmpeg(rawVideoFile, rawAudioFile, muxedFile, log)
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

    private suspend fun tryDownloadRedgifs(
        redgifsUrl: String,
        jobDir: File,
        taskId: String,
        title: String,
        platform: String,
        allowYtDlpFallback: Boolean,
        onProgress: (Float, Long, String) -> Unit,
        log: (String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        val cleanUrl = RedditFallbackHelpers.unescapeHtmlAndJson(redgifsUrl).trim()
        val gifId = RedditFallbackHelpers.extractRedgifsId(cleanUrl)
        log("Attempting Redgifs extraction: url=$cleanUrl, id=${gifId ?: "unresolved"}")

        // 1. Direct Redgifs v2 API (temporary auth token -> metadata -> hd/sd MP4)
        if (gifId != null) {
            var token: String? = null
            val authUrl = "https://api.redgifs.com/v2/auth/temporary"
            runCatching {
                val authReq = Request.Builder()
                    .url(authUrl)
                    .header("User-Agent", browserUserAgent)
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(authReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    log("Redgifs auth GET $authUrl -> HTTP ${resp.code} (${body.length} chars)")
                    if (resp.isSuccessful && body.trimStart().startsWith("{")) {
                        token = JSONObject(body).optString("token").takeIf { it.isNotBlank() }
                        if (token == null) {
                            log("Redgifs auth response missing token field")
                        }
                    } else {
                        log("Redgifs auth failed: HTTP ${resp.code}")
                    }
                }
            }.onFailure {
                log("Redgifs auth exception: ${it.javaClass.simpleName}: ${it.message}")
            }

            val bearerToken = token
            if (!bearerToken.isNullOrBlank()) {
                var videoUrl: String? = null
                var qualityLabel = ""
                var metaTitle: String? = null
                val metaUrl = "https://api.redgifs.com/v2/gifs/$gifId"
                runCatching {
                    val metaReq = Request.Builder()
                        .url(metaUrl)
                        .header("User-Agent", browserUserAgent)
                        .header("Accept", "application/json")
                        .header("Authorization", "Bearer $bearerToken")
                        .build()
                    httpClient.newCall(metaReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        log("Redgifs metadata GET $metaUrl -> HTTP ${resp.code} (${body.length} chars)")
                        if (resp.isSuccessful && body.trimStart().startsWith("{")) {
                            val gifObj = JSONObject(body).optJSONObject("gif")
                            val urlsObj = gifObj?.optJSONObject("urls")
                            val hd = urlsObj?.optString("hd")?.takeIf { it.startsWith("http") }
                            val sd = urlsObj?.optString("sd")?.takeIf { it.startsWith("http") }
                            if (hd != null) {
                                videoUrl = hd
                                qualityLabel = "hd"
                            } else if (sd != null) {
                                videoUrl = sd
                                qualityLabel = "sd"
                            } else {
                                log("Redgifs metadata missing gif.urls.hd and gif.urls.sd")
                            }
                            metaTitle = gifObj?.optString("title")?.takeIf { it.isNotBlank() }
                        } else {
                            log("Redgifs metadata failed: HTTP ${resp.code}")
                        }
                    }
                }.onFailure {
                    log("Redgifs metadata exception: ${it.javaClass.simpleName}: ${it.message}")
                }

                val targetVideoUrl = videoUrl
                if (!targetVideoUrl.isNullOrBlank()) {
                    val outFile = File(jobDir, "${taskId}_redgifs.mp4")
                    log("Redgifs downloading $qualityLabel stream: $targetVideoUrl")
                    val ok = okHttpDownloadToFile(
                        urlStr = targetVideoUrl,
                        outFile = outFile,
                        cookiesText = null,
                        userAgent = browserUserAgent,
                        minBytes = 1024L,
                        log = log
                    ) { pct, eta, line ->
                        onProgress(pct, eta, line)
                    }
                    if (ok && outFile.exists() && outFile.length() > 1024L) {
                        onProgress(1f, 0L, "Done")
                        log("Redgifs v2 download succeeded ($qualityLabel): ${outFile.name} (${outFile.length()} B)")
                        val resolvedTitle = title.takeIf { it.isNotBlank() && it != "Reddit post" }
                            ?: metaTitle
                            ?: "Redgifs video"
                        return ExtractedMedia(
                            mediaType = MediaType.VIDEO,
                            mediaFiles = listOf(outFile),
                            thumbFile = null,
                            title = resolvedTitle.take(120),
                            platform = platform,
                            durationMs = readDurationMs(outFile),
                            fileSizeBytes = outFile.length()
                        )
                    } else {
                        log("Redgifs v2 download failed for $qualityLabel URL")
                    }
                }
            }
        }

        // 2. Fall back to executeYtDlpAttempt on the extracted Redgifs URL when v2 API fails
        if (allowYtDlpFallback) {
            log("Redgifs v2 API failed — falling back to yt-dlp for $cleanUrl")
            runCatching {
                ensureInitialized()
                val ytSubDir = File(jobDir, "redgifs_ytdlp").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val result = executeYtDlpAttempt(
                    url = cleanUrl,
                    taskId = taskId,
                    jobDir = ytSubDir,
                    platform = platform,
                    cookiesFile = null,
                    extraArgs = listOf("--user-agent" to browserUserAgent),
                    onProgress = onProgress,
                    logBuilder = logBuilder
                )
                if (result != null) {
                    log("Redgifs yt-dlp fallback succeeded: ${result.mediaFiles.firstOrNull()?.name}")
                    val resolvedTitle = title.takeIf { it.isNotBlank() && it != "Reddit post" } ?: result.title
                    return result.copy(title = resolvedTitle.take(120), platform = platform)
                }
                log("Redgifs yt-dlp fallback returned no media files")
            }.onFailure {
                log("Redgifs yt-dlp fallback error: ${it.javaClass.simpleName}: ${it.message}")
            }
        }

        return null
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
            val cookieHeader = if (host.contains("reddit.com")) {
                RedditFallbackHelpers.buildRedditCookieHeader(cookiesText, host)
            } else {
                cookiesText?.let { RedditFallbackHelpers.buildCookieHeader(it, host) }
            }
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
                    val redirectedFrom = resp.priorResponse?.request?.url
                    val redirectNote = if (redirectedFrom != null) " (redirected from $redirectedFrom)" else ""
                    log("Share hop ${hop + 1}: HTTP ${resp.code} ${resp.request.url}$redirectNote -> Location=${location ?: "none"}")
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
        val isAnimated = meta.optString("e").equals("AnimatedImage", ignoreCase = true)
        val raw = if (isAnimated) {
            source.optString("mp4")
                .ifBlank { source.optString("gif") }
                .ifBlank { source.optString("u") }
        } else {
            source.optString("u")
                .ifBlank { source.optString("mp4") }
                .ifBlank { source.optString("gif") }
        }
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

    private data class IgSlide(val url: String, val isVideo: Boolean)
    private data class IgFallbackResult(
        val media: ExtractedMedia?,
        val failureReason: String? = null
    )

    private suspend fun tryInstagramFallback(
        url: String,
        jobDir: File,
        taskId: String,
        cookieText: String?,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): IgFallbackResult {
        val statusCodes = LinkedHashSet<Int>()
        val slideStatusCodes = LinkedHashSet<Int>()
        var sawLoginRedirect = false
        var lastErrorMsg: String? = null

        fun formatRedirectInfo(resp: okhttp3.Response): String {
            val hops = mutableListOf<String>()
            var cur = resp.priorResponse
            while (cur != null) {
                val loc = cur.header("Location")
                hops.add("HTTP ${cur.code} ${cur.request.url}${if (!loc.isNullOrBlank()) " -> $loc" else ""}")
                cur = cur.priorResponse
            }
            return if (hops.isEmpty()) "" else " [redirects: ${hops.reversed().joinToString(" | ")}]"
        }

        fun wasRedirectedToLogin(resp: okhttp3.Response): Boolean {
            if (resp.request.url.toString().contains("/accounts/login", ignoreCase = true)) return true
            var cur = resp.priorResponse
            while (cur != null) {
                val loc = cur.header("Location").orEmpty()
                if (loc.contains("/accounts/login", ignoreCase = true) ||
                    cur.request.url.toString().contains("/accounts/login", ignoreCase = true)
                ) return true
                cur = cur.priorResponse
            }
            return false
        }

        fun buildFailureReason(hasSession: Boolean, totalSlidesFound: Int): String {
            if (totalSlidesFound > 0) {
                val codeSuffix = if (slideStatusCodes.isNotEmpty()) {
                    "HTTP ${slideStatusCodes.joinToString("/")}"
                } else {
                    lastErrorMsg ?: "no bytes received"
                }
                return "Instagram found $totalSlidesFound slide(s) but download failed ($codeSuffix)"
            }
            if (sawLoginRedirect) {
                return if (hasSession) {
                    "Instagram redirected to /accounts/login (session expired or challenge required)"
                } else {
                    "Instagram redirected to /accounts/login (add cookies in Settings)"
                }
            }
            if (429 in statusCodes) {
                return "Instagram returned HTTP 429 (rate-limited)"
            }
            if (401 in statusCodes) {
                return "Instagram returned HTTP 401 (unauthorized — refresh cookies in Settings)"
            }
            if (403 in statusCodes) {
                return "Instagram returned HTTP 403 (forbidden / blocked)"
            }
            val errorCodes = statusCodes.filter { it >= 400 }
            if (errorCodes.isNotEmpty()) {
                return "Instagram returned HTTP ${errorCodes.joinToString("/")} (0 slides found)"
            }
            if (!lastErrorMsg.isNullOrBlank()) {
                return "Instagram fallback failed: $lastErrorMsg"
            }
            val seenSuffix = if (statusCodes.isNotEmpty()) " (HTTP ${statusCodes.joinToString("/")})" else ""
            return "Instagram fallback found 0 slides$seenSuffix"
        }

        return runCatching {
            val shortcode = extractInstagramShortcode(url)
            val isReelUrl = Regex("""instagram\.com/reels?/""", RegexOption.IGNORE_CASE).containsMatchIn(url)
            val cleanUrl = if (shortcode != null) {
                "https://www.instagram.com/p/$shortcode/"
            } else {
                url.substringBefore('?').trimEnd('/') + "/"
            }

            // Always pull persisted cookies from SecureCookieStore if not already provided
            val effectiveCookieText = cookieText?.takeIf { it.isNotBlank() }
                ?: runCatching { SecureCookieStore(context).getCookies() }.getOrNull()
            val cookieHeader = effectiveCookieText?.let {
                RedditFallbackHelpers.buildCookieHeader(it, "www.instagram.com")
            }
            val csrfToken = extractCookieValue(effectiveCookieText, "csrftoken")
            val hasSession = !extractCookieValue(effectiveCookieText, "sessionid").isNullOrBlank()
            val hasDsUserId = !extractCookieValue(effectiveCookieText, "ds_user_id").isNullOrBlank()

            logBuilder.appendLine(
                "IG extractor: shortcode=${shortcode ?: "none"}, isReel=$isReelUrl, sessionid=$hasSession, csrftoken=${!csrfToken.isNullOrBlank()}, ds_user_id=$hasDsUserId"
            )

            val slides = mutableListOf<IgSlide>()
            var postTitle = "Instagram post"

            fun buildIgHeaders(
                authCookie: String?,
                isJson: Boolean,
                userAgent: String = browserUserAgent
            ): Map<String, String> = buildMap {
                put("User-Agent", userAgent)
                put("Referer", "https://www.instagram.com/")
                put("X-IG-App-ID", "936619743392459")
                put("Accept-Language", "en-US,en;q=0.9")
                if (isJson) {
                    put("Accept", "application/json")
                    put("X-Requested-With", "XMLHttpRequest")
                    if (!csrfToken.isNullOrBlank()) put("X-CSRFToken", csrfToken)
                } else {
                    put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }
                if (!authCookie.isNullOrBlank()) put("Cookie", authCookie)
            }

            fun tryJsonEndpoint(
                endpointUrl: String,
                label: String,
                authCookie: String?,
                userAgent: String = browserUserAgent
            ): Boolean {
                // Only record failure diagnostics from authenticated attempts when cookies exist
                val trackFailure = authCookie != null || cookieHeader.isNullOrBlank()
                return runCatching {
                    val req = Request.Builder().url(endpointUrl).apply {
                        buildIgHeaders(authCookie, isJson = true, userAgent = userAgent)
                            .forEach { (k, v) -> header(k, v) }
                    }.build()
                    httpClient.newCall(req).execute().use { resp ->
                        val finalUrl = resp.request.url.toString()
                        val redirectInfo = formatRedirectInfo(resp)
                        val redirectedToLogin = wasRedirectedToLogin(resp)
                        if (trackFailure) {
                            statusCodes.add(resp.code)
                            if (redirectedToLogin) sawLoginRedirect = true
                        }
                        val body = resp.body?.string()
                        if (redirectedToLogin) {
                            logBuilder.appendLine("IG $label skipped: HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo (redirected to /accounts/login)")
                            return@use false
                        }
                        if (!resp.isSuccessful || body.isNullOrBlank() || !body.trimStart().startsWith("{")) {
                            val errMsg = if (!body.isNullOrBlank() && body.trimStart().startsWith("{")) {
                                runCatching { JSONObject(body).optString("message").take(200) }.getOrNull()
                                    ?.takeIf { it.isNotBlank() }?.let { ", message=\"$it\"" }.orEmpty()
                            } else ""
                            logBuilder.appendLine("IG $label skipped: HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo, len=${body?.length ?: 0}$errMsg")
                            return@use false
                        }
                        val root = JSONObject(body)
                        val media = root.optJSONObject("data")?.optJSONObject("shortcode_media")
                            ?: root.optJSONObject("data")?.optJSONObject("xdt_api__v1__media__shortcode__web_info")
                                ?.optJSONArray("items")?.optJSONObject(0)
                            ?: root.optJSONObject("graphql")?.optJSONObject("shortcode_media")
                            ?: root.optJSONArray("items")?.optJSONObject(0)
                            ?: run {
                                val topKeys = buildList {
                                    val iter = root.keys()
                                    while (iter.hasNext() && size < 20) add(iter.next())
                                }
                                val msgDetail = if ("message" in topKeys) {
                                    root.optString("message").take(200)
                                        .takeIf { it.isNotBlank() }?.let { ", message=\"$it\"" }.orEmpty()
                                } else ""
                                logBuilder.appendLine("IG $label had no media node (HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo, keys=[${topKeys.joinToString(",")}]${msgDetail})")
                                return@use false
                            }
                        val parsed = parseInstagramMediaObject(media)
                        if (parsed.first.isNotEmpty()) {
                            slides.clear()
                            slides.addAll(parsed.first)
                            if (parsed.second.isNotBlank()) postTitle = parsed.second
                            logBuilder.appendLine("IG $label parsed ${slides.size} slide(s) in exact order (HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo)")
                            return@use true
                        }
                        logBuilder.appendLine("IG $label returned 0 slides (HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo)")
                        false
                    }
                }.onFailure {
                    if (trackFailure) {
                        lastErrorMsg = it.message ?: it.javaClass.simpleName
                    }
                    logBuilder.appendLine("IG $label error: ${it.javaClass.simpleName}: ${it.message}")
                }.getOrDefault(false)
            }

            // 0. yt-dlp metadata dump (--ignore-no-formats-error) for photos & carousels
            val (ytMetaSlides, ytMetaTitle) = tryYtDlpInstagramMetadataDump(
                url = url,
                jobDir = jobDir,
                taskId = taskId,
                effectiveCookieText = effectiveCookieText,
                logBuilder = logBuilder
            )
            if (ytMetaSlides.isNotEmpty()) {
                slides.addAll(ytMetaSlides)
                if (!ytMetaTitle.isNullOrBlank()) postTitle = ytMetaTitle
            }

            // 1. JSON API endpoints (authenticated first if cookies exist)
            if (slides.isEmpty()) {
                val jsonEndpoints = buildList {
                    if (shortcode != null && isReelUrl) {
                        add(Triple("https://www.instagram.com/reel/$shortcode/?__a=1&__d=dis", "reel?__a=1", browserUserAgent))
                    }
                    add(Triple("${cleanUrl}?__a=1&__d=dis", "?__a=1", browserUserAgent))
                    if (shortcode != null) {
                        shortcodeToMediaId(shortcode)?.let { mediaId ->
                            add(Triple("https://i.instagram.com/api/v1/media/$mediaId/info/", "media_info", instagramAppUserAgent))
                        }
                        add(
                            Triple(
                                "https://www.instagram.com/graphql/query/?query_hash=b3055c01b4b222b8a47dc12b090e4e64&variables=%7B%22shortcode%22%3A%22$shortcode%22%7D",
                                "graphql",
                                browserUserAgent
                            )
                        )
                    }
                }
                for ((endpoint, label, ua) in jsonEndpoints) {
                    if (slides.isNotEmpty()) break
                    if (tryJsonEndpoint(endpoint, label, cookieHeader, ua)) break
                    if (!cookieHeader.isNullOrBlank() && tryJsonEndpoint(endpoint, "$label(no-cookie)", null, ua)) break
                }
            }

            // 2. HTML + /embed/captioned/ fallback (authenticated first, then cookie-free)
            if (slides.isEmpty()) {
                val pages = buildList {
                    if (shortcode != null) {
                        if (isReelUrl) {
                            add("https://www.instagram.com/reel/$shortcode/embed/captioned/")
                            add("https://www.instagram.com/reel/$shortcode/")
                        }
                        add("https://www.instagram.com/p/$shortcode/embed/captioned/")
                        add("https://www.instagram.com/p/$shortcode/")
                    } else {
                        add("${cleanUrl}embed/captioned/")
                        add(cleanUrl)
                    }
                }
                val headerCandidates = buildList {
                    if (!cookieHeader.isNullOrBlank()) add(cookieHeader)
                    add(null)
                }

                for (authHeader in headerCandidates) {
                    if (slides.isNotEmpty()) break
                    val mode = if (authHeader != null) "auth" else "cookie-free"
                    // Only record failure diagnostics from authenticated attempts when cookies exist
                    val trackFailure = authHeader != null || cookieHeader.isNullOrBlank()
                    for (page in pages) {
                        val req = Request.Builder().url(page).apply {
                            buildIgHeaders(authHeader, isJson = false).forEach { (k, v) -> header(k, v) }
                        }.build()
                        val html = runCatching {
                            httpClient.newCall(req).execute().use { resp ->
                                val finalUrl = resp.request.url.toString()
                                val redirectInfo = formatRedirectInfo(resp)
                                val redirectedToLogin = wasRedirectedToLogin(resp)
                                if (trackFailure) {
                                    statusCodes.add(resp.code)
                                    if (redirectedToLogin) sawLoginRedirect = true
                                }
                                if (redirectedToLogin) {
                                    logBuilder.appendLine("IG HTML skipped ($mode, $page): HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo (redirected to /accounts/login)")
                                    return@use null
                                }
                                if (!resp.isSuccessful) {
                                    logBuilder.appendLine("IG HTML skipped ($mode, $page): HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo")
                                    return@use null
                                }
                                val body = resp.body?.string()
                                logBuilder.appendLine("IG HTML fetched ($mode, $page): HTTP ${resp.code}, finalUrl=$finalUrl$redirectInfo, len=${body?.length ?: 0}")
                                body
                            }
                        }.onFailure {
                            if (trackFailure) {
                                lastErrorMsg = it.message ?: it.javaClass.simpleName
                            }
                            logBuilder.appendLine("IG HTML error ($mode, $page): ${it.javaClass.simpleName}: ${it.message}")
                        }.getOrNull() ?: continue

                        val seenPaths = mutableSetOf<String>()

                        fun addSlideUnique(rawUrl: String, isVideo: Boolean) {
                            val clean = rawUrl.unescapeJsonUrl()
                            if (!clean.startsWith("http")) return
                            if (!isVideo && !isAllowedIgMediaUrl(clean)) return
                            val pathKey = runCatching { URI(clean).path }.getOrNull() ?: clean
                            if (seenPaths.add(pathKey)) {
                                slides.add(IgSlide(clean, isVideo))
                            }
                        }

                        // A. Scan all <script type="application/json"...>...</script> SSR blocks
                        val scriptJsonRegex = Regex(
                            """<script[^>]*type=["']application/json["'][^>]*>(.*?)</script>""",
                            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                        )
                        val scriptBlocks = scriptJsonRegex.findAll(html).map { it.groupValues[1] }.toList()
                        var parsedBlockCount = 0
                        var fallbackCandidateMedia: JSONObject? = null
                        for ((blockIdx, rawBlock) in scriptBlocks.withIndex()) {
                            if (!rawBlock.contains("carousel_media") &&
                                !rawBlock.contains("edge_sidecar_to_children") &&
                                !rawBlock.contains("image_versions2") &&
                                !rawBlock.contains("video_versions") &&
                                !rawBlock.contains("display_url") &&
                                !rawBlock.contains("display_uri")
                            ) {
                                continue
                            }
                            parsedBlockCount++
                            val rootObj = runCatching { JSONObject(rawBlock.trim()) }.getOrNull() ?: continue
                            val exactMatch = if (shortcode != null) {
                                findInstagramMediaInJson(rootObj, shortcode, requireShortcodeMatch = true)
                            } else {
                                null
                            }
                            if (exactMatch != null) {
                                val parsed = parseInstagramMediaObject(exactMatch)
                                if (parsed.first.isNotEmpty()) {
                                    slides.clear()
                                    slides.addAll(parsed.first)
                                    if (parsed.second.isNotBlank()) postTitle = parsed.second
                                    logBuilder.appendLine(
                                        "IG SSR JSON matched shortcode=$shortcode in script[$blockIdx]: ${slides.size} slide(s)"
                                    )
                                    break
                                }
                            } else if (fallbackCandidateMedia == null) {
                                fallbackCandidateMedia = findInstagramMediaInJson(
                                    rootObj,
                                    shortcode,
                                    requireShortcodeMatch = false
                                )
                            }
                        }
                        if (slides.isEmpty() && fallbackCandidateMedia != null) {
                            val parsed = parseInstagramMediaObject(fallbackCandidateMedia)
                            if (parsed.first.isNotEmpty()) {
                                slides.clear()
                                slides.addAll(parsed.first)
                                if (parsed.second.isNotBlank()) postTitle = parsed.second
                                logBuilder.appendLine(
                                    "IG SSR JSON fallback matched (scanned ${scriptBlocks.size} scripts, parsed $parsedBlockCount): ${slides.size} slide(s)"
                                )
                            }
                        } else if (slides.isEmpty() && scriptBlocks.isNotEmpty()) {
                            logBuilder.appendLine(
                                "IG SSR JSON scanned ${scriptBlocks.size} script block(s) ($parsedBlockCount candidate JSON): 0 media matched"
                            )
                        }

                        // B. Try parsing embedded shortcode_media JSON directly if present in HTML/embed script
                        if (slides.isEmpty()) {
                            val embeddedJson = Regex("""gql_data["']?\s*[:=]\s*(\{.*?"shortcode_media".*?\})\s*[;,<]""")
                                .find(html)?.groupValues?.getOrNull(1)
                                ?: Regex("""window\.__additionalDataLoaded\([^,]+,\s*(\{.*?"shortcode_media".*?\})\s*\);""")
                                    .find(html)?.groupValues?.getOrNull(1)
                            if (embeddedJson != null) {
                                runCatching {
                                    val obj = JSONObject(embeddedJson)
                                    val media = obj.optJSONObject("graphql")?.optJSONObject("shortcode_media")
                                        ?: obj.optJSONObject("shortcode_media")
                                    if (media != null) {
                                        val parsed = parseInstagramMediaObject(media)
                                        if (parsed.first.isNotEmpty()) {
                                            slides.clear()
                                            slides.addAll(parsed.first)
                                            if (parsed.second.isNotBlank()) postTitle = parsed.second
                                        }
                                    }
                                }
                            }
                        }

                        // C. Fallback regex extraction preserving slide order (videos + full-res images)
                        if (slides.isEmpty()) {
                            Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""").findAll(html).forEach { m ->
                                addSlideUnique(m.groupValues[1], isVideo = true)
                            }
                            val displayUrlMatches = Regex(""""display_url"\s*:\s*"(https?:[^"]+)"""")
                                .findAll(html).toList()
                            displayUrlMatches.forEach { m ->
                                addSlideUnique(m.groupValues[1], isVideo = false)
                            }
                            if (displayUrlMatches.isEmpty()) {
                                Regex(""""display_uri"\s*:\s*"(https?:[^"]+)"""").findAll(html).forEach { m ->
                                    addSlideUnique(m.groupValues[1], isVideo = false)
                                }
                            }
                            if (slides.isEmpty()) {
                                val urlRegex = Regex(""""url"\s*:\s*"(https?:[^"]+)"""")
                                val widthRegex = Regex(""""width"\s*:\s*(\d+)""")
                                val heightRegex = Regex(""""height"\s*:\s*(\d+)""")
                                for (candidatesBody in extractCandidateArrayBodies(html)) {
                                    var bestUrl: String? = null
                                    var bestArea = -1L
                                    for (objMatch in Regex("""\{([^}]+)\}""").findAll(candidatesBody)) {
                                        val objText = objMatch.groupValues[1]
                                        val rawUrl = urlRegex.find(objText)?.groupValues?.getOrNull(1) ?: continue
                                        val cleanUrl = rawUrl.unescapeJsonUrl()
                                        if (!isAllowedIgMediaUrl(cleanUrl)) continue
                                        val w = widthRegex.find(objText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                                        val h = heightRegex.find(objText)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                                        val area = w * h
                                        if (bestUrl == null || area > bestArea) {
                                            bestArea = area
                                            bestUrl = cleanUrl
                                        }
                                    }
                                    if (bestUrl == null) {
                                        bestUrl = urlRegex.findAll(candidatesBody)
                                            .map { it.groupValues[1].unescapeJsonUrl() }
                                            .firstOrNull { isAllowedIgMediaUrl(it) }
                                    }
                                    if (bestUrl != null) addSlideUnique(bestUrl, isVideo = false)
                                }
                            }
                            if (slides.isEmpty()) {
                                val srcsetPatterns = listOf(
                                    Regex("""class=["'][^"']*EmbeddedMediaImage[^"']*["'][^>]+srcset=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                                    Regex("""srcset=["']([^"']+)["'][^>]+class=["'][^"']*EmbeddedMediaImage[^"']*["']""", RegexOption.IGNORE_CASE)
                                )
                                for (pattern in srcsetPatterns) {
                                    pattern.findAll(html).forEach { m ->
                                        val best = m.groupValues[1]
                                            .replace("&amp;", "&")
                                            .split(",")
                                            .mapNotNull { part ->
                                                val tokens = part.trim().split(Regex("\\s+"))
                                                val u = tokens.firstOrNull() ?: return@mapNotNull null
                                                val w = tokens.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0
                                                u to w
                                            }
                                            .maxByOrNull { it.second }
                                            ?.first
                                        if (best != null) addSlideUnique(best, isVideo = false)
                                    }
                                    if (slides.isNotEmpty()) break
                                }
                            }
                            if (slides.isEmpty()) {
                                val ogRegex = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                val ogReversedRegex = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""", RegexOption.IGNORE_CASE)
                                val ogUrl = ogRegex.find(html)?.groupValues?.getOrNull(1)
                                    ?: ogReversedRegex.find(html)?.groupValues?.getOrNull(1)
                                ogUrl?.replace("&amp;", "&")
                                    ?.let { addSlideUnique(it, isVideo = false) }
                            }
                        }

                        if (slides.isNotEmpty()) break
                    }
                }
            }

            if (slides.isEmpty()) {
                val reason = buildFailureReason(hasSession = hasSession, totalSlidesFound = 0)
                logBuilder.appendLine("Instagram native extractor found 0 slides ($reason).")
                return IgFallbackResult(null, reason)
            }

            val slideList = slides.take(30)
            val downloadedFiles = mutableListOf<File>()
            slideList.forEachIndexed { idx, slide ->
                val label = if (slide.isVideo) "video" else "photo"
                onProgress(
                    (idx + 1).toFloat() / slideList.size.coerceAtLeast(1),
                    0L,
                    "Downloading $label ${idx + 1}/${slideList.size}"
                )
                val slideUrl = slide.url.unescapeJsonUrl()
                val defaultExt = if (slide.isVideo) "mp4" else "jpg"
                val ext = UrlUtils.inferExtensionFromUrl(slideUrl, defaultExt)
                val suffix = if (idx == 0) "" else "_$idx"
                val outFile = File(jobDir, "${taskId}${suffix}.$ext")
                var authStatusRecorded = false
                val ok = okHttpDownloadInstagramSlide(slideUrl, outFile, cookieHeader, logBuilder) { code ->
                    authStatusRecorded = true
                    slideStatusCodes.add(code)
                } || (cookieHeader != null && okHttpDownloadInstagramSlide(slideUrl, outFile, null, logBuilder) { code ->
                    if (!authStatusRecorded) {
                        slideStatusCodes.add(code)
                    }
                })
                if (ok) {
                    downloadedFiles.add(outFile)
                } else {
                    logBuilder.appendLine("IG slide ${idx + 1} download failed: ${slideUrl.take(100)}")
                }
            }

            if (downloadedFiles.isEmpty()) {
                val reason = buildFailureReason(hasSession = hasSession, totalSlidesFound = slideList.size)
                logBuilder.appendLine("Instagram native extractor failed to download any slide bytes ($reason).")
                return IgFallbackResult(null, reason)
            }

            val isSingleVideo = downloadedFiles.size == 1 &&
                downloadedFiles.first().extension.lowercase() in videoExts
            val durationMs = if (isSingleVideo) readDurationMs(downloadedFiles.first()) else 0L
            logBuilder.appendLine("Instagram native extractor saved ${downloadedFiles.size}/${slideList.size} slide(s)")

            IgFallbackResult(
                media = ExtractedMedia(
                    mediaType = if (isSingleVideo) MediaType.VIDEO else MediaType.PHOTO,
                    mediaFiles = downloadedFiles,
                    thumbFile = if (isSingleVideo) null else downloadedFiles.first(),
                    title = postTitle,
                    platform = "Instagram",
                    durationMs = durationMs,
                    fileSizeBytes = downloadedFiles.sumOf { it.length() }
                )
            )
        }.getOrElse {
            val msg = it.message ?: it.javaClass.simpleName
            logBuilder.appendLine("Instagram fallback error: ${it.javaClass.simpleName}: $msg")
            IgFallbackResult(null, "Instagram fallback error: $msg")
        }
    }

    private suspend fun tryYtDlpInstagramMetadataDump(
        url: String,
        jobDir: File,
        taskId: String,
        effectiveCookieText: String?,
        logBuilder: StringBuilder
    ): Pair<List<IgSlide>, String?> {
        val slides = mutableListOf<IgSlide>()
        var extractedTitle: String? = null
        var tempCookieCopy: File? = null
        try {
            ensureInitialized()
            jobDir.mkdirs()
            if (!effectiveCookieText.isNullOrBlank()) {
                tempCookieCopy = File(jobDir, "igmeta_cookies_${taskId}.txt").apply {
                    writeText(effectiveCookieText)
                }
            }
            val request = YoutubeDLRequest(url).apply {
                addOption("-j")
                addOption("--ignore-no-formats-error")
                addOption("--skip-download")
                addOption("--no-warnings")
                addOption("--no-check-certificates")
                addOption("--user-agent", browserUserAgent)
                if (tempCookieCopy != null) {
                    addOption("--cookies", tempCookieCopy.absolutePath)
                }
            }
            val response = YoutubeDL.getInstance().execute(request, "${taskId}_igmeta")
            val entries = mutableListOf<JSONObject>()
            response.out.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (!line.startsWith("{")) return@forEach
                val obj = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                val nested = obj.optJSONArray("entries")
                if (nested != null && nested.length() > 0) {
                    for (i in 0 until nested.length()) {
                        nested.optJSONObject(i)?.let { entries.add(it) }
                    }
                } else {
                    entries.add(obj)
                }
            }

            for (entry in entries) {
                if (extractedTitle == null) {
                    val candidate = entry.optString("description")
                        .ifBlank { entry.optString("title") }
                        .trim()
                    if (candidate.isNotBlank()) {
                        extractedTitle = candidate.take(100)
                    }
                }

                // Prefer a real video format (vcodec != "none", direct mp4 URL starting with http)
                var bestCombinedVideoUrl: String? = null
                var bestCombinedArea = -1L
                var bestMp4VideoUrl: String? = null
                var bestMp4Area = -1L
                var bestOtherVideoUrl: String? = null
                var bestOtherArea = -1L
                val formats = entry.optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val fmt = formats.optJSONObject(i) ?: continue
                        val fmtUrl = fmt.optString("url").unescapeJsonUrl()
                        if (!fmtUrl.startsWith("http")) continue
                        val protocol = fmt.optString("protocol").lowercase()
                        if (protocol.contains("m3u8")) continue
                        val ext = fmt.optString("ext").lowercase()
                        val vcodec = fmt.optString("vcodec").lowercase()
                        val acodec = fmt.optString("acodec").lowercase()
                        if (vcodec == "none") continue
                        val isRealVideo = vcodec.isNotBlank() && vcodec != "none"
                        val isMp4 = ext == "mp4"
                        if (!isRealVideo && !isMp4) continue
                        val area = fmt.optLong("width", 0L) * fmt.optLong("height", 0L)
                        val isCombined = isRealVideo && acodec.isNotBlank() && acodec != "none"
                        when {
                            isCombined && isMp4 -> {
                                if (bestCombinedVideoUrl == null || area > bestCombinedArea) {
                                    bestCombinedArea = area
                                    bestCombinedVideoUrl = fmtUrl
                                }
                            }
                            isMp4 -> {
                                if (bestMp4VideoUrl == null || area > bestMp4Area) {
                                    bestMp4Area = area
                                    bestMp4VideoUrl = fmtUrl
                                }
                            }
                            isRealVideo -> {
                                if (bestOtherVideoUrl == null || area > bestOtherArea) {
                                    bestOtherArea = area
                                    bestOtherVideoUrl = fmtUrl
                                }
                            }
                        }
                    }
                }
                val directEntryVideo = entry.optString("url").unescapeJsonUrl().takeIf { u ->
                    u.startsWith("http") &&
                        entry.optString("ext").equals("mp4", ignoreCase = true) &&
                        !entry.optString("vcodec").equals("none", ignoreCase = true)
                }
                val videoUrl = bestCombinedVideoUrl ?: bestMp4VideoUrl ?: bestOtherVideoUrl ?: directEntryVideo
                if (videoUrl != null) {
                    slides.add(IgSlide(videoUrl, isVideo = true))
                    continue
                }

                // Otherwise pick highest-resolution photo from thumbnails, falling back to thumbnail
                var bestThumbUrl: String? = null
                var bestThumbArea = -1L
                val thumbs = entry.optJSONArray("thumbnails")
                if (thumbs != null) {
                    for (i in 0 until thumbs.length()) {
                        val t = thumbs.optJSONObject(i) ?: continue
                        val u = t.optString("url").unescapeJsonUrl()
                        if (!u.startsWith("http")) continue
                        val area = t.optLong("width", 0L) * t.optLong("height", 0L)
                        if (bestThumbUrl == null || area > bestThumbArea) {
                            bestThumbArea = area
                            bestThumbUrl = u
                        }
                    }
                }
                val photoUrl = bestThumbUrl
                    ?: entry.optString("thumbnail").unescapeJsonUrl().takeIf { it.startsWith("http") }
                if (photoUrl != null) {
                    slides.add(IgSlide(photoUrl, isVideo = false))
                }
            }

            val errTail = if (slides.isEmpty() && response.err.isNotBlank()) {
                " | err: ${response.err.take(400)}"
            } else ""
            logBuilder.appendLine(
                "IG yt-dlp -j --ignore-no-formats-error returned ${entries.size} entry/entries, extracted ${slides.size} slide(s)$errTail"
            )
        } catch (t: Throwable) {
            logBuilder.appendLine(
                "IG yt-dlp -j --ignore-no-formats-error error: ${t.javaClass.simpleName}: ${t.message?.take(400)}"
            )
        } finally {
            runCatching { tempCookieCopy?.delete() }
        }
        return slides to extractedTitle
    }

    private fun isAllowedIgMediaUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        return !(url.contains("profile_pic") ||
            url.contains("s150x150") ||
            url.contains("s240x240") ||
            url.contains("s320x320") ||
            url.contains("static.cdninstagram.com"))
    }

    private fun isInstagramMediaNode(obj: JSONObject): Boolean {
        return obj.has("carousel_media") ||
            obj.has("edge_sidecar_to_children") ||
            obj.has("image_versions2") ||
            obj.has("video_versions") ||
            obj.has("display_url") ||
            obj.has("display_uri")
    }

    private fun extractInstagramShortcodeFromNode(obj: JSONObject): String? {
        return obj.optString("code").takeIf { it.isNotBlank() }
            ?: obj.optString("shortcode").takeIf { it.isNotBlank() }
    }

    private fun findInstagramMediaInJson(
        node: Any?,
        targetShortcode: String?,
        requireShortcodeMatch: Boolean,
        depth: Int = 0
    ): JSONObject? {
        if (node == null || depth > 40) return null
        when (node) {
            is JSONObject -> {
                // Fast path: xdt_api__v1__media__shortcode__web_info.items[0]
                node.optJSONObject("xdt_api__v1__media__shortcode__web_info")
                    ?.optJSONArray("items")
                    ?.let { items ->
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i) ?: continue
                            if (!isInstagramMediaNode(item)) continue
                            val itemCode = extractInstagramShortcodeFromNode(item)
                            if (!requireShortcodeMatch || targetShortcode.isNullOrBlank() || itemCode == targetShortcode) {
                                if (parseInstagramMediaObject(item).first.isNotEmpty()) return item
                            }
                        }
                    }

                if (isInstagramMediaNode(node)) {
                    val nodeCode = extractInstagramShortcodeFromNode(node)
                    val matchesTarget = !requireShortcodeMatch ||
                        targetShortcode.isNullOrBlank() ||
                        nodeCode == targetShortcode
                    if (matchesTarget && parseInstagramMediaObject(node).first.isNotEmpty()) {
                        return node
                    }
                }

                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val found = findInstagramMediaInJson(
                        node = node.opt(key),
                        targetShortcode = targetShortcode,
                        requireShortcodeMatch = requireShortcodeMatch,
                        depth = depth + 1
                    )
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findInstagramMediaInJson(
                        node = node.opt(i),
                        targetShortcode = targetShortcode,
                        requireShortcodeMatch = requireShortcodeMatch,
                        depth = depth + 1
                    )
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun extractCandidateArrayBodies(html: String): List<String> {
        val result = mutableListOf<String>()
        val keyRegex = Regex(""""candidates"\s*:\s*\[""")
        for (match in keyRegex.findAll(html)) {
            val startIdx = match.range.last + 1
            var depth = 1
            var inString = false
            var escape = false
            var i = startIdx
            val limit = minOf(html.length, startIdx + 50_000)
            while (i < limit && depth > 0) {
                val ch = html[i]
                if (inString) {
                    if (escape) {
                        escape = false
                    } else if (ch == '\\') {
                        escape = true
                    } else if (ch == '"') {
                        inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '[' -> depth++
                        ']' -> depth--
                    }
                }
                i++
            }
            if (depth == 0) {
                result.add(html.substring(startIdx, i - 1))
            }
        }
        return result
    }

    private fun parseInstagramMediaObject(media: JSONObject): Pair<List<IgSlide>, String> {
        val slides = mutableListOf<IgSlide>()
        val title = media.optJSONObject("edge_media_to_caption")
            ?.optJSONArray("edges")?.optJSONObject(0)
            ?.optJSONObject("node")?.optString("text")?.take(100)
            ?: media.optJSONObject("caption")?.optString("text")?.take(100)
            ?: "Instagram post"

        fun cleanImgUrl(raw: String?): String? =
            raw?.unescapeJsonUrl()?.takeIf { isAllowedIgMediaUrl(it) }

        fun cleanVidUrl(raw: String?): String? =
            raw?.unescapeJsonUrl()?.takeIf { it.startsWith("http") }

        // 1. Mobile/web carousel_media array (exact order, preserves mixed video + photo slides)
        val carousel = media.optJSONArray("carousel_media")
        if (carousel != null && carousel.length() > 0) {
            for (i in 0 until carousel.length()) {
                val slideObj = carousel.optJSONObject(i) ?: continue
                val vidUrl = cleanVidUrl(slideObj.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url"))
                    ?: cleanVidUrl(slideObj.optString("video_url"))
                if (vidUrl != null) {
                    slides.add(IgSlide(vidUrl, isVideo = true))
                } else {
                    val imgUrl = pickBestIgCandidateUrl(slideObj)
                        ?: cleanImgUrl(slideObj.optString("display_url"))
                        ?: cleanImgUrl(slideObj.optString("display_uri"))
                    if (imgUrl != null) slides.add(IgSlide(imgUrl, isVideo = false))
                }
            }
            return slides to title
        }

        // 2. GraphQL edge_sidecar_to_children (exact order, preserves mixed video + photo slides)
        val edges = media.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
        if (edges != null && edges.length() > 0) {
            for (i in 0 until edges.length()) {
                val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                val vidUrl = cleanVidUrl(node.optString("video_url"))
                    ?: cleanVidUrl(node.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url"))
                if (vidUrl != null) {
                    slides.add(IgSlide(vidUrl, isVideo = true))
                } else {
                    val imgUrl = cleanImgUrl(node.optString("display_url"))
                        ?: cleanImgUrl(node.optString("display_uri"))
                        ?: pickBestIgCandidateUrl(node)
                    if (imgUrl != null) slides.add(IgSlide(imgUrl, isVideo = false))
                }
            }
            return slides to title
        }

        // 3. Single video or single photo
        val singleVideo = cleanVidUrl(media.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url"))
            ?: cleanVidUrl(media.optString("video_url"))
        if (singleVideo != null) {
            slides.add(IgSlide(singleVideo, isVideo = true))
        } else {
            val singleImg = pickBestIgCandidateUrl(media)
                ?: cleanImgUrl(media.optString("display_url"))
                ?: cleanImgUrl(media.optString("display_uri"))
            if (singleImg != null) slides.add(IgSlide(singleImg, isVideo = false))
        }
        return slides to title
    }

    private fun okHttpDownloadInstagramSlide(
        urlStr: String,
        outFile: File,
        cookieHeader: String?,
        logBuilder: StringBuilder,
        onHttpStatus: ((Int) -> Unit)? = null
    ): Boolean {
        return runCatching {
            val cleanUrl = urlStr.unescapeJsonUrl()
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", browserUserAgent)
                .header("Referer", "https://www.instagram.com/")
                .apply { if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader) }
                .build()
            val mode = if (cookieHeader.isNullOrBlank()) "no-cookie" else "auth"
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    onHttpStatus?.invoke(resp.code)
                    logBuilder.appendLine("IG slide GET failed ($mode): HTTP ${resp.code}, url=${resp.request.url}")
                    return@use false
                }
                val body = resp.body ?: run {
                    onHttpStatus?.invoke(resp.code)
                    logBuilder.appendLine("IG slide GET empty body ($mode): HTTP ${resp.code}, url=${resp.request.url}")
                    return@use false
                }
                outFile.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (outFile.length() < 512L) {
                    onHttpStatus?.invoke(resp.code)
                    logBuilder.appendLine("IG slide GET body too small ($mode, ${outFile.length()} B): HTTP ${resp.code}, url=${resp.request.url}")
                    outFile.delete()
                    false
                } else {
                    logBuilder.appendLine("IG slide GET ok ($mode): HTTP ${resp.code} (${outFile.length()} B), url=${resp.request.url}")
                    true
                }
            }
        }.onFailure {
            logBuilder.appendLine("IG slide GET error: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(false)
    }

    private fun extractInstagramShortcode(url: String): String? {
        val match = Regex("""instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(url)
        return match?.groupValues?.getOrNull(1)
    }

    private fun shortcodeToMediaId(shortcode: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        return runCatching {
            var id = java.math.BigInteger.ZERO
            val base = java.math.BigInteger.valueOf(64L)
            for (ch in shortcode) {
                val idx = alphabet.indexOf(ch)
                if (idx < 0) return null
                id = id.multiply(base).add(java.math.BigInteger.valueOf(idx.toLong()))
            }
            id.toString()
        }.getOrNull()
    }

    private fun extractCookieValue(cookieText: String?, name: String): String? {
        if (cookieText.isNullOrBlank()) return null
        cookieText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split('\t')
            if (parts.size >= 7 && parts[5] == name) {
                return parts[6]
            }
        }
        return null
    }

    private fun pickBestIgCandidateUrl(obj: JSONObject): String? {
        val candidates = obj.optJSONObject("image_versions2")?.optJSONArray("candidates") ?: return null
        var bestUrl: String? = null
        var bestArea = -1L
        for (i in 0 until candidates.length()) {
            val c = candidates.optJSONObject(i) ?: continue
            val u = c.optString("url").unescapeJsonUrl()
            if (!isAllowedIgMediaUrl(u)) continue
            val area = c.optLong("width", 0L) * c.optLong("height", 0L)
            if (bestUrl == null || area > bestArea) {
                bestArea = area
                bestUrl = u
            }
        }
        return bestUrl
    }

    private fun executeYtDlpAudioAttempt(
        url: String,
        taskId: String,
        jobDir: File,
        platform: String,
        cookiesFile: File?,
        referer: String?,
        userAgent: String?,
        cookieHeader: String?,
        convertToM4a: Boolean,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        val request = YoutubeDLRequest(url).apply {
            addOption("-f", "bestaudio/best")
            if (convertToM4a) {
                addOption("-x")
                addOption("--audio-format", "m4a")
            }
            addOption("--no-playlist")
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
            if (!referer.isNullOrBlank()) {
                addOption("--referer", referer)
            }
            addOption("--user-agent", userAgent?.takeIf { it.isNotBlank() } ?: browserUserAgent)
            if (!cookieHeader.isNullOrBlank()) {
                addOption("--add-header", "Cookie: $cookieHeader")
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

        val allFiles = jobDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
        val infoTitle = readTitleFromInfoJson(allFiles.firstOrNull { it.extension.equals("json", true) })
        val thumbFile = allFiles.firstOrNull { it.extension.lowercase() in imageExts && it.length() > 1024L }

        val candidateAudioFiles = allFiles.filter {
            it.extension.lowercase() in audioExts && it.length() > 1024L
        }
        val primaryAudio = candidateAudioFiles.maxByOrNull { it.length() }
            ?: allFiles.filter {
                val ext = it.extension.lowercase()
                ext !in imageExts && ext != "json" && ext != "txt" && ext != "part" && ext != "ytdl" && it.length() > 1024L
            }.maxByOrNull { it.length() }
            ?: return null

        val durationMs = readDurationMs(primaryAudio)
        val fallbackTitle = primaryAudio.nameWithoutExtension
            .removePrefix("${taskId}_")
            .removePrefix("001")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { filenameTitleFromUrl(url, "$platform track") }

        return ExtractedMedia(
            mediaType = MediaType.AUDIO,
            mediaFiles = listOf(primaryAudio),
            thumbFile = thumbFile,
            title = infoTitle.ifBlank { fallbackTitle }.take(120),
            platform = platform,
            durationMs = durationMs,
            fileSizeBytes = primaryAudio.length()
        )
    }

    private fun downloadDirectAudio(
        urlStr: String,
        jobDir: File,
        taskId: String,
        platform: String,
        cookieHeader: String?,
        referer: String? = null,
        userAgent: String? = null,
        onProgress: (Float, Long, String) -> Unit,
        logBuilder: StringBuilder
    ): ExtractedMedia? {
        return runCatching {
            val reqBuilder = Request.Builder()
                .url(urlStr)
                .header("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: browserUserAgent)
            if (!referer.isNullOrBlank()) reqBuilder.header("Referer", referer)
            if (!cookieHeader.isNullOrBlank()) reqBuilder.header("Cookie", cookieHeader)

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                logBuilder.appendLine("[DirectAudio] HTTP ${resp.code} for $urlStr")
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val defaultExt = when {
                    contentType.contains("mpeg") || contentType.contains("mp3") -> "mp3"
                    contentType.contains("mp4") || contentType.contains("m4a") -> "m4a"
                    contentType.contains("aac") -> "aac"
                    contentType.contains("ogg") -> "ogg"
                    contentType.contains("opus") -> "opus"
                    contentType.contains("flac") -> "flac"
                    contentType.contains("wav") -> "wav"
                    else -> "m4a"
                }
                val ext = UrlUtils.inferExtensionFromUrl(urlStr, defaultExt)
                val outFile = File(jobDir, "$taskId.$ext")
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
                            if (total > 0L) {
                                val pct = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                                val speed = downloaded / elapsedSec
                                val eta = if (speed > 0) ((total - downloaded) / speed).toLong() else 0L
                                onProgress(pct, eta, "Downloading audio")
                            }
                        }
                    }
                }
                if (outFile.length() < 1024L) {
                    outFile.delete()
                    return null
                }
                ExtractedMedia(
                    mediaType = MediaType.AUDIO,
                    mediaFiles = listOf(outFile),
                    thumbFile = null,
                    title = filenameTitleFromUrl(urlStr, "$platform track"),
                    platform = platform,
                    durationMs = readDurationMs(outFile),
                    fileSizeBytes = outFile.length()
                )
            }
        }.onFailure { err ->
            logBuilder.appendLine("[DirectAudio] Error: ${err.message}")
        }.getOrNull()
    }

    private fun downloadDirectVideo(
        urlStr: String,
        jobDir: File,
        taskId: String,
        platform: String,
        cookieHeader: String?,
        referer: String? = null,
        userAgent: String? = null,
        onProgress: (Float, Long, String) -> Unit
    ): ExtractedMedia? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: browserUserAgent)
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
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
        cookieHeader: String?,
        referer: String? = null,
        userAgent: String? = null
    ): File? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: browserUserAgent)
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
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
                "Reddit blocked this request — tap Retry or inspect log"
            msg.contains("login", true) || msg.contains("cookies", true) || msg.contains("Sign in", true) ->
                if (hasCookies) "$platform requires private access (fallback exhausted)"
                else "$platform post unavailable without session (fallback exhausted)"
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

    override suspend fun expandPlaylistUrls(
        url: String,
        cookiesFile: File?
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val isMusic = UrlUtils.isMusicYouTubeUrl(url)
            val tempCookieCopy = cookiesFile?.takeIf { it.exists() && it.length() > 10L }?.let { src ->
                runCatching {
                    val copy = File.createTempFile("rv_pl_", ".txt", context.cacheDir)
                    copy.writeText(src.readText())
                    copy
                }.getOrNull()
            }
            try {
                val request = YoutubeDLRequest(url).apply {
                    addOption("--flat-playlist")
                    addOption("--dump-single-json")
                    addOption("--no-warnings")
                    addOption("--no-check-certificates")
                    addOption("--user-agent", browserUserAgent)
                    if (tempCookieCopy != null) {
                        addOption("--cookies", tempCookieCopy.absolutePath)
                    }
                }
                val response = YoutubeDL.getInstance().execute(request, "pl_${url.hashCode()}")
                val out = response.out.trim()
                if (out.isBlank()) {
                    throw ExtractorException(
                        "Could not read playlist entries",
                        response.err.take(2000)
                    )
                }
                val jsonStart = out.indexOf('{')
                if (jsonStart < 0) {
                    throw ExtractorException(
                        "Unexpected playlist response",
                        out.take(2000)
                    )
                }
                val root = JSONObject(out.substring(jsonStart))
                val entries = root.optJSONArray("entries") ?: JSONArray()
                val urls = LinkedHashSet<String>()
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    val rawUrl = entry.optString("url").trim()
                    val webpageUrl = entry.optString("webpage_url").trim()
                    val id = entry.optString("id").trim()
                    val resolved = when {
                        rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) -> rawUrl
                        webpageUrl.startsWith("http://", true) || webpageUrl.startsWith("https://", true) -> webpageUrl
                        id.isNotBlank() && isMusic -> "https://music.youtube.com/watch?v=$id"
                        id.isNotBlank() -> "https://www.youtube.com/watch?v=$id"
                        rawUrl.isNotBlank() && !rawUrl.contains('/') && isMusic -> "https://music.youtube.com/watch?v=$rawUrl"
                        rawUrl.isNotBlank() && !rawUrl.contains('/') -> "https://www.youtube.com/watch?v=$rawUrl"
                        else -> ""
                    }
                    if (resolved.isNotBlank() && UrlUtils.isValidHttpUrl(resolved)) {
                        urls.add(resolved)
                    }
                }
                urls.toList()
            } finally {
                runCatching { tempCookieCopy?.delete() }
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
