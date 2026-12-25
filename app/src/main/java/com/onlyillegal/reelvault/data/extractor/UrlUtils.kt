package com.onlyillegal.reelvault.data.extractor

import java.net.URI

object UrlUtils {
    private val URL_REGEX = Regex("""https?://[^\s<>"'\]\)]+""", RegexOption.IGNORE_CASE)

    fun extractFirstUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = URL_REGEX.find(raw.trim())?.value ?: return null
        return match.trimEnd('.', ',', ';', ')', ']', '!')
    }

    fun isValidHttpUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val trimmed = raw.trim()
        return (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) &&
            runCatching { URI(trimmed).host?.isNotBlank() == true }.getOrDefault(false)
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".mp4") || clean.endsWith(".mov") ||
            clean.endsWith(".webm") || clean.endsWith(".m4v")
    }

    fun isDirectImageUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".jpg") || clean.endsWith(".jpeg") ||
            clean.endsWith(".png") || clean.endsWith(".webp") ||
            clean.endsWith(".gif") || clean.endsWith(".heic")
    }

    fun isDirectAudioUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".mp3") || clean.endsWith(".m4a") ||
            clean.endsWith(".aac") || clean.endsWith(".ogg") ||
            clean.endsWith(".opus") || clean.endsWith(".flac") ||
            clean.endsWith(".wav")
    }

    fun isInstagramUrl(url: String): Boolean {
        val host = hostOf(url)
        return host.contains("instagram.com") || host.contains("instagr.am")
    }

    fun isRedditUrl(url: String): Boolean {
        val host = hostOf(url)
        return host.contains("reddit.com") || host.contains("redd.it") ||
            host.contains("v.redd.it") || host.contains("reddit.app.link")
    }

    fun isYouTubeUrl(url: String): Boolean {
        val host = hostOf(url)
        return host.contains("youtube.com") || host.contains("youtu.be")
    }

    fun inferExtensionFromUrl(url: String, defaultExt: String): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        val ext = clean.substringAfterLast('.', "")
        return if (ext in setOf(
                "mp4", "mov", "webm", "m4v", "mkv",
                "jpg", "jpeg", "png", "webp", "gif", "heic",
                "mp3", "m4a", "aac", "ogg", "opus", "flac", "wav"
            )
        ) {
            ext
        } else {
            defaultExt
        }
    }

    fun inferPlatform(url: String): String {
        val host = hostOf(url)
        return when {
            isRedditUrl(url) -> "Reddit"
            isInstagramUrl(url) -> "Instagram"
            isYouTubeUrl(url) -> "YouTube"
            host.contains("twitter.com") || host.contains("x.com") || host.contains("t.co") -> "X"
            host.contains("tiktok.com") -> "TikTok"
            isDirectMediaUrl(url) || isDirectImageUrl(url) || isDirectAudioUrl(url) -> "Direct"
            host.isNotBlank() -> host.removePrefix("www.").substringBefore('.').replaceFirstChar { it.uppercase() }
            else -> "Link"
        }
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
}
