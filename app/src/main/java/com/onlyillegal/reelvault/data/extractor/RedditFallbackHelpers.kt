package com.onlyillegal.reelvault.data.extractor

import java.net.URI

/**
 * Pure-Kotlin helpers for the native Reddit JSON fallback so URL canonicalization,
 * cookie header matching, audio candidate derivation, and WAF detection are all
 * deterministic and unit-testable without an Android runtime.
 */
object RedditFallbackHelpers {

    const val REDDIT_API_USER_AGENT = "android:onlyillegal.reelvault:v1.0 (by /u/reelvault)"
    const val OLD_REDDIT_HOST = "old.reddit.com"

    val REDDIT_AUDIO_CANDIDATES: List<String> = listOf(
        "CMAF_AUDIO_128.mp4",
        "CMAF_AUDIO_64.mp4",
        "DASH_AUDIO_128.mp4",
        "DASH_audio.mp4"
    )

    private val SUBREDDIT_POST_REGEX = Regex(
        """/(?:r|u|user)/([^/?#]+)/comments/([a-z0-9]+)""",
        RegexOption.IGNORE_CASE
    )
    private val BARE_POST_REGEX = Regex(
        """/comments/([a-z0-9]+)""",
        RegexOption.IGNORE_CASE
    )
    private val SHARE_PATH_REGEX = Regex(
        """/(?:r/[^/?#]+/)?s/[a-z0-9_-]+""",
        RegexOption.IGNORE_CASE
    )
    private val REDGIFS_PATH_ID_REGEX = Regex(
        """/(?:watch|ifr|gifs/detail)/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Returns true for Reddit share/short links that must be redirected before
     * requesting `.json?raw_json=1`.
     */
    fun isRedditShareLink(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty()
        return host == "redd.it" ||
            host == "www.redd.it" ||
            host.endsWith("reddit.app.link") ||
            host == "v.redd.it" ||
            (host.contains("reddit.com") && SHARE_PATH_REGEX.containsMatchIn(path))
    }

    /**
     * Canonicalizes any Reddit post URL onto `https://old.reddit.com/.../comments/<id>/`
     * so `.json?raw_json=1` avoids modern shreddit WAF pages and keeps a consistent host
     * for cookie matching. Returns `null` if the URL does not identify a post.
     */
    fun canonicalizeToOldRedditPostUrl(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (!host.contains("reddit.com")) return null
        val path = uri.path.orEmpty()
        if (SHARE_PATH_REGEX.containsMatchIn(path)) return null

        SUBREDDIT_POST_REGEX.find(path)?.let { match ->
            val segment = if (match.value.lowercase().startsWith("/r/")) "r" else "user"
            val owner = match.groupValues[1]
            val postId = match.groupValues[2]
            return "https://$OLD_REDDIT_HOST/$segment/$owner/comments/$postId/"
        }

        BARE_POST_REGEX.find(path)?.let { match ->
            val postId = match.groupValues[1]
            return "https://$OLD_REDDIT_HOST/comments/$postId/"
        }

        return null
    }

    /**
     * Converts a canonical or raw Reddit post URL into the `old.reddit.com` JSON URL
     * with `?raw_json=1`.
     */
    fun toOldRedditJsonUrl(url: String): String {
        val canonical = canonicalizeToOldRedditPostUrl(url)
        if (canonical != null) {
            return "${canonical}.json?raw_json=1"
        }
        val clean = url.substringBefore('#').substringBefore('?').trimEnd('/')
        val oldHostUrl = runCatching {
            val uri = URI(clean)
            val path = uri.path.orEmpty().trimEnd('/')
            if (path.endsWith(".json", ignoreCase = true)) {
                "https://$OLD_REDDIT_HOST$path?raw_json=1"
            } else {
                "https://$OLD_REDDIT_HOST$path/.json?raw_json=1"
            }
        }.getOrNull()
        return oldHostUrl ?: if (clean.endsWith(".json", ignoreCase = true)) {
            "$clean?raw_json=1"
        } else {
            "$clean/.json?raw_json=1"
        }
    }

    /**
     * Derives candidate Reddit DASH/CMAF audio stream URLs next to `fallback_url`.
     */
    fun buildRedditAudioCandidateUrls(fallbackVideoUrl: String): List<String> {
        val clean = fallbackVideoUrl.substringBefore('#').substringBefore('?').trim()
        val lastSlash = clean.lastIndexOf('/')
        if (lastSlash <= "https://".length) return emptyList()
        val baseDir = clean.substring(0, lastSlash + 1)
        return REDDIT_AUDIO_CANDIDATES.map { filename -> "$baseDir$filename" }
    }

    /**
     * Parses a Netscape-format `cookies.txt` file body and returns deduplicated
     * `name=value` pairs matching [targetHost].
     */
    fun parseNetscapeCookiesForHost(cookiesText: String, targetHost: String): List<Pair<String, String>> {
        val normalizedHost = targetHost.lowercase().trim()
        if (normalizedHost.isBlank()) return emptyList()
        val byName = LinkedHashMap<String, String>()
        cookiesText.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split('\t')
            if (parts.size >= 7) {
                val domain = parts[0].trimStart('.').lowercase()
                val name = parts[5].trim()
                val value = parts[6].trim()
                if (name.isNotEmpty() && (normalizedHost == domain || normalizedHost.endsWith(".$domain"))) {
                    byName[name] = value
                }
            }
        }
        return byName.entries.map { it.key to it.value }
    }

    fun buildCookieHeader(cookiesText: String, targetHost: String): String? {
        val pairs = parseNetscapeCookiesForHost(cookiesText, targetHost)
        return pairs.takeIf { it.isNotEmpty() }?.joinToString("; ") { "${it.first}=${it.second}" }
    }

    /**
     * Parses Netscape cookies for [targetHost] and always ensures `over18=1` is present
     * so Reddit does not gate NSFW posts behind age interstitials.
     */
    fun buildRedditCookieHeader(cookiesText: String?, targetHost: String): String {
        val byName = LinkedHashMap<String, String>()
        if (!cookiesText.isNullOrBlank()) {
            parseNetscapeCookiesForHost(cookiesText, targetHost).forEach { (k, v) ->
                byName[k] = v
            }
        }
        byName["over18"] = "1"
        return byName.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /**
     * Ensures a Netscape cookie file payload contains `.reddit.com ... over18 1`,
     * creating a minimal Netscape header when [cookiesText] is blank.
     */
    fun ensureOver18InNetscapeCookies(cookiesText: String?): String {
        val over18Line = ".reddit.com\tTRUE\t/\tFALSE\t0\tover18\t1"
        val base = cookiesText?.trimEnd()
        if (base.isNullOrBlank()) {
            return "# Netscape HTTP Cookie File\n$over18Line\n"
        }
        val hasOver18 = base.lineSequence().any { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@any false
            val parts = trimmed.split('\t')
            parts.size >= 7 &&
                parts[0].trimStart('.').lowercase().let { it == "reddit.com" || it.endsWith(".reddit.com") } &&
                parts[5].trim() == "over18" &&
                parts[6].trim() == "1"
        }
        return if (hasOver18) "$base\n" else "$base\n$over18Line\n"
    }

    /**
     * Safe cookie summary for logs — never exposes raw cookie values.
     */
    fun summarizeCookieHeader(cookieHeader: String?): String {
        if (cookieHeader.isNullOrBlank()) return "none"
        val names = cookieHeader.split(';')
            .mapNotNull { part -> part.substringBefore('=').trim().takeIf { it.isNotEmpty() } }
        val preview = names.take(8).joinToString(",") + if (names.size > 8) ",…" else ""
        return "${names.size} cookie(s) [$preview]"
    }

    fun isRedditJsonPayload(body: String): Boolean {
        val trimmed = body.trimStart()
        return trimmed.startsWith('[') || trimmed.startsWith('{')
    }

    fun shouldTriggerWebViewFallback(
        statusCode: Int,
        contentType: String?,
        body: String
    ): Boolean {
        if (statusCode == 403 || statusCode == 429 || statusCode == 503 || statusCode == 451) {
            return true
        }
        val lowerType = contentType.orEmpty().lowercase()
        val lowerBody = body.take(2000).lowercase()
        val looksLikeHtml = lowerType.contains("text/html") ||
            lowerBody.trimStart().startsWith("<!doctype") ||
            lowerBody.trimStart().startsWith("<html")
        if (looksLikeHtml) return true
        if (statusCode in 200..299 && !isRedditJsonPayload(body)) return true
        if (lowerBody.contains("unable to access") ||
            lowerBody.contains("blocked by network security") ||
            lowerBody.contains("whoa there, pardner") ||
            lowerBody.contains("prove your humanity") ||
            lowerBody.contains("captcha")
        ) {
            return true
        }
        return false
    }

    fun unescapeHtmlAndJson(raw: String): String =
        raw.replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u003d", "=")
            .replace("\\u003D", "=")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#x3D;", "=")
            .replace("&#x3d;", "=")
            .replace("&#x2F;", "/")
            .replace("&#x2f;", "/")
            .replace("&#39;", "'")

    /**
     * Returns true if [url] points to a `redgifs.com` host (including subdomains).
     */
    fun isRedgifsUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val cleaned = unescapeHtmlAndJson(url).trim()
        val host = runCatching { URI(cleaned).host?.lowercase().orEmpty() }.getOrDefault("")
        return host.contains("redgifs.com")
    }

    /**
     * Returns the first unescaped non-blank candidate URL matching `redgifs.com`.
     */
    fun findRedgifsUrl(vararg candidates: String?): String? {
        for (raw in candidates) {
            if (raw.isNullOrBlank()) continue
            val cleaned = unescapeHtmlAndJson(raw).trim()
            if (isRedgifsUrl(cleaned)) return cleaned
        }
        return null
    }

    /**
     * Extracts the lowercase Redgifs gif ID from `/watch/<id>`, `/ifr/<id>`,
     * `/gifs/detail/<id>`, or direct media filenames (e.g. `FooBar-mobile.mp4`).
     */
    fun extractRedgifsId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val cleaned = unescapeHtmlAndJson(url).trim()
        val uri = runCatching { URI(cleaned) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (!host.contains("redgifs.com")) return null
        val path = uri.path.orEmpty()
        REDGIFS_PATH_ID_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { id ->
            return id.lowercase()
        }
        val lastSeg = path.trimEnd('/').substringAfterLast('/').substringBefore('.')
        if (lastSeg.isNotBlank() && lastSeg.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            val normalized = lastSeg
                .removeSuffix("-mobile")
                .removeSuffix("-size_restricted")
                .removeSuffix("-poster")
            if (normalized.isNotBlank() &&
                !normalized.equals("watch", ignoreCase = true) &&
                !normalized.equals("ifr", ignoreCase = true) &&
                !normalized.equals("detail", ignoreCase = true)
            ) {
                return normalized.lowercase()
            }
        }
        return null
    }
}
