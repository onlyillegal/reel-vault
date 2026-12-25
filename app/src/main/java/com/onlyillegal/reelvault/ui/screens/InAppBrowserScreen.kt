package com.onlyillegal.reelvault.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.theme.VaultColors
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_DETECTED_STREAMS = 30
private const val DEFAULT_START_URL = "https://www.google.com"

data class DetectedStream(
    val url: String,
    val cleanUrl: String,
    val badge: String, // MP4 / HLS / DASH / WEBM
    val host: String,
    val filename: String
)

internal fun loadAdblockHosts(context: Context): HashSet<String> {
    val hosts = HashSet<String>(128)
    runCatching {
        context.assets.open("adblock_hosts.txt").bufferedReader().useLines { lines ->
            lines.forEach { raw ->
                val domain = raw.trim().lowercase().removeSuffix(".")
                if (domain.isNotEmpty()) {
                    hosts.add(domain)
                }
            }
        }
    }
    return hosts
}

internal fun isBlockedAdHost(host: String?, blocklist: Set<String>): Boolean {
    if (host.isNullOrBlank() || blocklist.isEmpty()) return false
    var candidate = host.trim().lowercase().removeSuffix(".")
    while (candidate.contains('.')) {
        if (candidate in blocklist) return true
        candidate = candidate.substringAfter('.')
    }
    return false
}

private fun resolveBrowserInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return DEFAULT_START_URL
    if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return trimmed
    }
    val looksLikeDomain = !trimmed.contains(' ') && trimmed.contains('.')
    return if (looksLikeDomain) {
        "https://$trimmed"
    } else {
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        "https://www.google.com/search?q=$encoded"
    }
}

private fun classifyMediaStream(rawUrl: String): DetectedStream? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }
    val cleanUrl = trimmed.substringBefore('#').substringBefore('?')
    val lower = cleanUrl.lowercase()

    // Ignore segments, subtitles, thumbnails, and sprites
    if (lower.endsWith(".ts") ||
        lower.endsWith(".m4s") ||
        lower.endsWith(".vtt") ||
        lower.endsWith(".srt") ||
        lower.endsWith(".jpg") ||
        lower.endsWith(".jpeg") ||
        lower.endsWith(".png") ||
        lower.endsWith(".webp") ||
        lower.endsWith(".gif") ||
        lower.endsWith(".svg") ||
        lower.contains("sprite") ||
        lower.contains("storyboard") ||
        lower.contains("thumb")
    ) {
        return null
    }

    val badge = when {
        lower.endsWith(".mp4") -> "MP4"
        lower.endsWith(".webm") -> "WEBM"
        lower.endsWith(".m3u8") -> "HLS"
        lower.endsWith(".mpd") -> "DASH"
        else -> return null
    }

    val uri = runCatching { URI(trimmed) }.getOrNull()
    val host = uri?.host?.lowercase()?.removePrefix("www.").orEmpty().ifBlank { "stream" }
    val rawName = cleanUrl.substringAfterLast('/').ifBlank { "media.${badge.lowercase()}" }
    return DetectedStream(
        url = trimmed,
        cleanUrl = cleanUrl.lowercase(),
        badge = badge,
        host = host,
        filename = rawName.take(64)
    )
}

private class GrabberJsBridge(
    private val onUrlFound: (String) -> Unit
) {
    @JavascriptInterface
    fun reportMedia(url: String?) {
        if (!url.isNullOrBlank()) {
            onUrlFound(url)
        }
    }
}

private const val MEDIA_SCAN_JS = """
(function() {
  try {
    function scan() {
      var els = document.querySelectorAll('video, video source, source');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        var src = el.currentSrc || el.src || el.getAttribute('src');
        if (src && src.indexOf('http') === 0 && window.ReelVaultGrabber) {
          window.ReelVaultGrabber.reportMedia(src);
        }
      }
    }
    scan();
    if (!window.__rvObserverInstalled && document.body && window.MutationObserver) {
      window.__rvObserverInstalled = true;
      var mo = new MutationObserver(function() { scan(); });
      mo.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] });
    }
  } catch (e) {}
})();
"""

/**
 * Minimal dark AMOLED In-App Browser with:
 * - Default-ON host-based adblocker (assets/adblock_hosts.txt)
 * - Popup blocking (WebChromeClient.onCreateWindow -> false)
 * - Non-DRM media sniffing via shouldInterceptRequest + JS <video>/<source> observer
 * - Floating "Download (N)" grabber pill -> bottom sheet with Main Vault / Private / Music destinations
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppBrowserScreen(
    initialUrl: String = DEFAULT_START_URL,
    onClose: () -> Unit,
    onDownloadStream: (
        streamUrl: String,
        category: VaultCategory,
        referer: String?,
        userAgent: String?,
        cookieHeader: String?
    ) -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val config = LocalGlassConfig.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val adblockHosts = remember(context) { loadAdblockHosts(context) }
    var adblockEnabled by remember { mutableStateOf(true) }
    val adblockEnabledRef = remember { AtomicBoolean(true) }

    var urlInput by remember { mutableStateOf(initialUrl) }
    var currentPageUrl by remember { mutableStateOf(initialUrl) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showStreamsSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val detectedStreams = remember { mutableStateListOf<DetectedStream>() }

    fun recordStream(rawUrl: String) {
        val stream = classifyMediaStream(rawUrl) ?: return
        mainHandler.post {
            if (detectedStreams.any { it.cleanUrl == stream.cleanUrl }) return@post
            detectedStreams.add(0, stream)
            if (detectedStreams.size > MAX_DETECTED_STREAMS) {
                detectedStreams.removeAt(detectedStreams.lastIndex)
            }
        }
    }

    fun navigateToInput() {
        val target = resolveBrowserInput(urlInput)
        urlInput = target
        keyboard?.hide()
        webViewRef?.loadUrl(target)
    }

    BackHandler(enabled = true) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.let { wv ->
                    wv.stopLoading()
                    wv.removeJavascriptInterface("ReelVaultGrabber")
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultColors.PitchBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal dark AMOLED browser toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0A0A0C))
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    enabled = canGoBack,
                    onClick = { webViewRef?.goBack() }
                )
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    enabled = canGoForward,
                    onClick = { webViewRef?.goForward() }
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Reload",
                    onClick = { webViewRef?.reload() }
                )

                // Editable URL / search bar
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF161619))
                        .border(1.dp, config.defaultBorderColor, RoundedCornerShape(18.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = VaultColors.TextPrimary,
                            fontSize = 12.sp
                        ),
                        cursorBrush = SolidColor(VaultColors.TextPrimary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { navigateToInput() }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Adblock shield toggle (ON by default)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (adblockEnabled) VaultColors.SavedCheck.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .clickable {
                            val next = !adblockEnabled
                            adblockEnabled = next
                            adblockEnabledRef.set(next)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = if (adblockEnabled) "Adblock ON" else "Adblock OFF",
                        tint = if (adblockEnabled) VaultColors.SavedCheck else VaultColors.TextTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                ToolbarIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close browser",
                    onClick = onClose
                )
            }

            // Thin loading progress bar under toolbar
            if (loadProgress in 1..99) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.10f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(loadProgress / 100f)
                            .height(2.dp)
                            .background(VaultColors.TextPrimary)
                    )
                }
            } else {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            }

            // WebView content
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            setSupportMultipleWindows(true) // Routed to onCreateWindow -> false to block ad popups
                            javaScriptCanOpenWindowsAutomatically = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = true
                            displayZoomControls = false
                        }
                        addJavascriptInterface(
                            GrabberJsBridge { foundUrl -> recordStream(foundUrl) },
                            "ReelVaultGrabber"
                        )
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress.coerceIn(0, 100)
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                // Block unwanted popup windows / ad redirects
                                return false
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUri = request?.url ?: return null
                                val host = reqUri.host
                                if (adblockEnabledRef.get() && isBlockedAdHost(host, adblockHosts)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                recordStream(reqUri.toString())
                                return null
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                val newUrl = url ?: return
                                mainHandler.post {
                                    currentPageUrl = newUrl
                                    urlInput = newUrl
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    detectedStreams.clear()
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                mainHandler.post {
                                    if (!url.isNullOrBlank()) {
                                        currentPageUrl = url
                                        urlInput = url
                                    }
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    loadProgress = 100
                                    view?.evaluateJavascript(MEDIA_SCAN_JS, null)
                                }
                            }
                        }
                        webViewRef = this
                        loadUrl(initialUrl)
                    }
                },
                update = { wv ->
                    if (webViewRef !== wv) webViewRef = wv
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }

        // Floating Download Grabber Pill
        AnimatedVisibility(
            visible = detectedStreams.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 22.dp)
        ) {
            LiquidGlassSurface(
                modifier = Modifier.clickable { showStreamsSheet = true },
                shape = RoundedCornerShape(26.dp),
                fillColor = VaultColors.GlassFillStrong,
                borderColor = config.specularBorderColor,
                borderWidth = 1.dp,
                specularAlpha = 0.14f
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = VaultColors.TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "Download (${detectedStreams.size})",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = VaultColors.TextPrimary
                    )
                }
            }
        }
    }

    // Detected streams & destination picker sheet
    if (showStreamsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStreamsSheet = false },
            sheetState = sheetState,
            containerColor = VaultColors.ElevatedSheet,
            contentColor = VaultColors.TextPrimary,
            scrimColor = Color.Black.copy(alpha = 0.65f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Detected Streams (${detectedStreams.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = VaultColors.TextPrimary
                    )
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultColors.TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                detectedStreams.clear()
                                showStreamsSheet = false
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                HorizontalDivider(color = config.defaultBorderColor)

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = detectedStreams,
                        key = { it.cleanUrl }
                    ) { stream ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF141417))
                                .border(1.dp, config.defaultBorderColor, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = stream.badge,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = VaultColors.TextPrimary
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stream.filename,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = VaultColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stream.host,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                        color = VaultColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StreamDestButton(
                                    icon = Icons.Rounded.SmartDisplay,
                                    label = "Vault",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val ref = webViewRef?.url ?: currentPageUrl
                                        val ua = webViewRef?.settings?.userAgentString
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(stream.url)
                                        }.getOrNull()
                                        showStreamsSheet = false
                                        onDownloadStream(stream.url, VaultCategory.SFW, ref, ua, cookie)
                                    }
                                )
                                StreamDestButton(
                                    icon = Icons.Rounded.Lock,
                                    label = "Private",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val ref = webViewRef?.url ?: currentPageUrl
                                        val ua = webViewRef?.settings?.userAgentString
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(stream.url)
                                        }.getOrNull()
                                        showStreamsSheet = false
                                        onDownloadStream(stream.url, VaultCategory.NSFW, ref, ua, cookie)
                                    }
                                )
                                StreamDestButton(
                                    icon = Icons.Rounded.MusicNote,
                                    label = "Music",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val ref = webViewRef?.url ?: currentPageUrl
                                        val ua = webViewRef?.settings?.userAgentString
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(stream.url)
                                        }.getOrNull()
                                        showStreamsSheet = false
                                        onDownloadStream(stream.url, VaultCategory.MUSIC, ref, ua, cookie)
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) VaultColors.TextPrimary else VaultColors.TextTertiary.copy(alpha = 0.5f),
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun StreamDestButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val config = LocalGlassConfig.current
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, config.defaultBorderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = VaultColors.TextPrimary,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = VaultColors.TextPrimary
        )
    }
}
