package com.onlyillegal.reelvault

import com.onlyillegal.reelvault.data.extractor.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun extractsUrlFromSharedText() {
        val raw = "Check this clip https://www.reddit.com/r/videos/comments/abc123/test/!"
        assertEquals(
            "https://www.reddit.com/r/videos/comments/abc123/test/",
            UrlUtils.extractFirstUrl(raw)
        )
    }

    @Test
    fun infersCommonPlatforms() {
        assertEquals("Reddit", UrlUtils.inferPlatform("https://v.redd.it/xyz"))
        assertEquals("Instagram", UrlUtils.inferPlatform("https://www.instagram.com/reel/abc/"))
        assertEquals("YouTube", UrlUtils.inferPlatform("https://youtube.com/shorts/123"))
        assertEquals("X", UrlUtils.inferPlatform("https://x.com/user/status/1"))
        assertEquals("Direct", UrlUtils.inferPlatform("https://cdn.example.com/clip.mp4?token=1"))
        assertEquals("Direct", UrlUtils.inferPlatform("https://cdn.example.com/photo.jpg?size=orig"))
    }

    @Test
    fun detectsDirectImagesAndPlatforms() {
        assertTrue(UrlUtils.isDirectImageUrl("https://i.redd.it/sample.png"))
        assertTrue(UrlUtils.isDirectImageUrl("https://example.com/img.webp?w=2048"))
        assertFalse(UrlUtils.isDirectImageUrl("https://example.com/video.mp4"))
        assertTrue(UrlUtils.isInstagramUrl("https://www.instagram.com/p/abc123/"))
        assertTrue(UrlUtils.isRedditUrl("https://old.reddit.com/r/pics/comments/123/"))
        assertTrue(UrlUtils.isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun validatesHttpUrls() {
        assertTrue(UrlUtils.isValidHttpUrl("https://example.com/video.mp4"))
        assertFalse(UrlUtils.isValidHttpUrl("not a url"))
        assertFalse(UrlUtils.isValidHttpUrl("ftp://example.com/file"))
    }
}
