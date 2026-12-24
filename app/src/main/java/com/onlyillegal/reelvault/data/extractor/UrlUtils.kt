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

    fun inferPlatform(url: String): String {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        return when {
            host.contains("reddit.com") || host.contains("redd.it") || host.contains("v.redd.it") -> "Reddit"
            host.contains("instagram.com") || host.contains("instagr.am") -> "Instagram"
            host.contains("youtube.com") || host.contains("youtu.be") -> "YouTube"
            host.contains("twitter.com") || host.contains("x.com") || host.contains("t.co") -> "X"
            host.contains("tiktok.com") -> "TikTok"
            isDirectMediaUrl(url) -> "Direct"
            host.isNotBlank() -> host.removePrefix("www.").substringBefore('.').replaceFirstChar { it.uppercase() }
            else -> "Link"
        }
    }
}
