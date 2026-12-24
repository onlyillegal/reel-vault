package com.onlyillegal.reelvault

import com.onlyillegal.reelvault.data.extractor.RedditFallbackHelpers
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedditFallbackTest {

    @Test
    fun detectsShareAndShortLinks() {
        assertTrue(RedditFallbackHelpers.isRedditShareLink("https://www.reddit.com/r/pics/s/AbC123xyz"))
        assertTrue(RedditFallbackHelpers.isRedditShareLink("https://reddit.com/s/9xYz_12"))
        assertTrue(RedditFallbackHelpers.isRedditShareLink("https://redd.it/1abcde"))
        assertTrue(RedditFallbackHelpers.isRedditShareLink("https://reddit.app.link/abc123"))
        assertTrue(RedditFallbackHelpers.isRedditShareLink("https://v.redd.it/xyz123"))
        assertTrue(UrlUtils.isRedditUrl("https://reddit.app.link/abc123"))

        assertFalse(RedditFallbackHelpers.isRedditShareLink("https://www.reddit.com/r/videos/comments/abc123/title/"))
        assertFalse(RedditFallbackHelpers.isRedditShareLink("https://old.reddit.com/r/pics/comments/abc123/"))
    }

    @Test
    fun canonicalizesPostUrlsToOldReddit() {
        assertEquals(
            "https://old.reddit.com/r/videos/comments/1abcde/",
            RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(
                "https://www.reddit.com/r/videos/comments/1abcde/cool_slug/?utm_source=share"
            )
        )
        assertEquals(
            "https://old.reddit.com/user/alice/comments/9xyz/",
            RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(
                "https://reddit.com/u/alice/comments/9xyz/my_post/"
            )
        )
        assertEquals(
            "https://old.reddit.com/comments/1abcde/",
            RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(
                "https://www.reddit.com/comments/1abcde/"
            )
        )
        assertNull(
            RedditFallbackHelpers.canonicalizeToOldRedditPostUrl(
                "https://www.reddit.com/r/videos/s/AbCd123"
            )
        )
        assertEquals(
            "https://old.reddit.com/r/videos/comments/1abcde/.json?raw_json=1",
            RedditFallbackHelpers.toOldRedditJsonUrl(
                "https://www.reddit.com/r/videos/comments/1abcde/cool_slug/?ref=share"
            )
        )
    }

    @Test
    fun derivesExactAudioCandidatesFromFallbackUrl() {
        val candidates = RedditFallbackHelpers.buildRedditAudioCandidateUrls(
            "https://v.redd.it/abc123/DASH_720.mp4?source=fallback"
        )
        assertEquals(
            listOf(
                "https://v.redd.it/abc123/CMAF_AUDIO_128.mp4",
                "https://v.redd.it/abc123/CMAF_AUDIO_64.mp4",
                "https://v.redd.it/abc123/DASH_AUDIO_128.mp4",
                "https://v.redd.it/abc123/DASH_audio.mp4"
            ),
            candidates
        )
    }

    @Test
    fun parsesAndMatchesCookiesWithoutLeakingValuesInSummary() {
        val netscape = """
            # Netscape HTTP Cookie File
            .reddit.com	TRUE	/	TRUE	1999999999	reddit_session	SECRET_VALUE_1
            old.reddit.com	FALSE	/	TRUE	1999999999	over18	1
            .instagram.com	TRUE	/	TRUE	1999999999	sessionid	IG_SECRET
        """.trimIndent()

        val header = RedditFallbackHelpers.buildCookieHeader(netscape, "old.reddit.com")
        assertNotNull(header)
        assertEquals("reddit_session=SECRET_VALUE_1; over18=1", header)

        val summary = RedditFallbackHelpers.summarizeCookieHeader(header)
        assertTrue(summary.contains("2 cookie(s)"))
        assertTrue(summary.contains("reddit_session"))
        assertTrue(summary.contains("over18"))
        assertFalse(summary.contains("SECRET_VALUE_1"))
        assertNull(RedditFallbackHelpers.buildCookieHeader(netscape, "redd.it"))
    }

    @Test
    fun detectsWafAndBlockedResponsesForWebViewFallback() {
        assertTrue(RedditFallbackHelpers.shouldTriggerWebViewFallback(403, "text/html", "<html>blocked</html>"))
        assertTrue(RedditFallbackHelpers.shouldTriggerWebViewFallback(429, "application/json", "{}"))
        assertTrue(
            RedditFallbackHelpers.shouldTriggerWebViewFallback(
                200,
                "application/json",
                "Your IP address is unable to access the Reddit API"
            )
        )
        assertTrue(
            RedditFallbackHelpers.shouldTriggerWebViewFallback(
                200,
                "text/html; charset=utf-8",
                "<!doctype html><html><title>Reddit</title></html>"
            )
        )
        assertFalse(
            RedditFallbackHelpers.shouldTriggerWebViewFallback(
                200,
                "application/json; charset=UTF-8",
                "[{\"kind\":\"Listing\",\"data\":{\"children\":[]}}]"
            )
        )
    }

    @Test
    fun usesRequiredCustomRedditApiUserAgent() {
        assertEquals(
            "android:onlyillegal.reelvault:v1.0 (by /u/reelvault)",
            RedditFallbackHelpers.REDDIT_API_USER_AGENT
        )
    }
}
