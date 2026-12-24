package com.onlyillegal.reelvault.data.extractor

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Off-screen headless Android WebView bridge for fetching Reddit post JSON using
 * real Chromium TLS fingerprints and live WebView cookies when OkHttp hits Reddit's
 * WAF (HTTP 403 / 429 / HTML block page).
 */
object RedditWebViewJsonFetcher {

    private const val BRIDGE_NAME = "ReelVaultBridge"
    private const val TIMEOUT_MS = 30_000L

    data class FetchResult(
        val jsonBody: String?,
        val fetchedUrl: String?,
        val statusCode: Int,
        val error: String?
    )

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    suspend fun fetchPostJson(
        context: Context,
        targetUrl: String,
        cookiesFile: File?,
        log: (String) -> Unit
    ): FetchResult {
        val deferred = CompletableDeferred<FetchResult>()
        val completed = AtomicBoolean(false)
        var webView: WebView? = null

        fun completeOnce(result: FetchResult) {
            if (completed.compareAndSet(false, true)) {
                deferred.complete(result)
            }
        }

        try {
            withContext(Dispatchers.Main.immediate) {
                log("WebView bridge: initializing off-screen WebView for $targetUrl")
                val appContext = context.applicationContext
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                // Seed cookies.txt into CookieManager without overwriting newer WebView cookies
                seedMissingCookiesIfPresent(cookiesFile, log)

                val wv = WebView(appContext)
                webView = wv
                cookieManager.setAcceptThirdPartyCookies(wv, true)

                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }

                val bridge = object {
                    @JavascriptInterface
                    fun onJson(path: String, status: Int, body: String) {
                        log("WebView bridge: JSON received from $path (HTTP $status, ${body.length} chars)")
                        completeOnce(
                            FetchResult(
                                jsonBody = body,
                                fetchedUrl = path,
                                statusCode = status,
                                error = null
                            )
                        )
                    }

                    @JavascriptInterface
                    fun onError(path: String, status: Int, detail: String) {
                        val snippet = detail.replace(Regex("""\s+"""), " ").take(300)
                        log("WebView bridge: fetch error at $path (HTTP $status): $snippet")
                        completeOnce(
                            FetchResult(
                                jsonBody = null,
                                fetchedUrl = path,
                                statusCode = status,
                                error = "HTTP $status: $snippet"
                            )
                        )
                    }

                    @JavascriptInterface
                    fun onLog(message: String) {
                        log("WebView bridge JS: $message")
                    }
                }

                wv.addJavascriptInterface(bridge, BRIDGE_NAME)

                wv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val nextUrl = request?.url?.toString().orEmpty()
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        if (scheme == "http" || scheme == "https") {
                            if (request?.isForMainFrame == true) {
                                log("WebView bridge: navigating -> $nextUrl")
                            }
                            return false
                        }
                        // Ignore reddit:// app deep links so we stay inside the browser
                        log("WebView bridge: ignored non-http redirect -> $nextUrl")
                        return true
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        val finishedUrl = url.orEmpty()
                        if (finishedUrl.isBlank() || finishedUrl == "about:blank") return
                        log("WebView bridge: page finished -> $finishedUrl")

                        val host = runCatching { URI(finishedUrl).host?.lowercase().orEmpty() }.getOrDefault("")
                        val path = runCatching { URI(finishedUrl).path.orEmpty() }.getOrDefault("")
                        val isStillShareLink = RedditFallbackHelpers.isRedditShareLink(finishedUrl)
                        if (isStillShareLink) {
                            log("WebView bridge: still on share link, waiting for redirect…")
                            return
                        }
                        if (!host.contains("reddit.com")) {
                            log("WebView bridge: non-reddit host ($host), waiting for redirect…")
                            return
                        }
                        if (path.startsWith("/login") || path.startsWith("/account/login")) {
                            completeOnce(
                                FetchResult(
                                    jsonBody = null,
                                    fetchedUrl = finishedUrl,
                                    statusCode = 401,
                                    error = "Redirected to Reddit login page (NSFW/private post requires session cookies)"
                                )
                            )
                            return
                        }

                        // Execute same-origin fetch for `location.pathname + '.json?raw_json=1'`
                        val js = """
                            (function() {
                              try {
                                var p = location.pathname || '/';
                                var target = p + '.json?raw_json=1';
                                if (!p.endsWith('/')) {
                                  target = p + '/.json?raw_json=1';
                                }
                                window.__rvFetched = window.__rvFetched || {};
                                if (window.__rvFetched[target]) return;
                                window.__rvFetched[target] = true;
                                $BRIDGE_NAME.onLog('fetching ' + location.origin + target);
                                fetch(target, {
                                  credentials: 'include',
                                  headers: { 'Accept': 'application/json' }
                                }).then(function(resp) {
                                  return resp.text().then(function(text) {
                                    var trimmed = (text || '').trim();
                                    if (resp.ok && (trimmed.startsWith('[') || trimmed.startsWith('{'))) {
                                      $BRIDGE_NAME.onJson(location.origin + target, resp.status, text);
                                    } else {
                                      $BRIDGE_NAME.onError(location.origin + target, resp.status, trimmed.slice(0, 400));
                                    }
                                  });
                                }).catch(function(err) {
                                  $BRIDGE_NAME.onError(location.origin + target, -1, String(err));
                                });
                              } catch (e) {
                                $BRIDGE_NAME.onError(String(location.href), -2, String(e));
                              }
                            })();
                        """.trimIndent()
                        view?.evaluateJavascript(js, null)
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?
                    ) {
                        if (request?.isForMainFrame == true) {
                            val code = errorResponse?.statusCode ?: -1
                            log("WebView bridge: main-frame HTTP $code on ${request.url}")
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            val desc = error?.description?.toString().orEmpty()
                            val code = error?.errorCode ?: -1
                            log("WebView bridge: main-frame error $code ($desc) on ${request.url}")
                        }
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?
                    ) {
                        log("WebView bridge: SSL error ${error?.primaryError} on ${error?.url}")
                        handler?.cancel()
                        completeOnce(
                            FetchResult(
                                jsonBody = null,
                                fetchedUrl = error?.url,
                                statusCode = -3,
                                error = "SSL error: ${error?.primaryError}"
                            )
                        )
                    }
                }

                wv.loadUrl(targetUrl)
            }

            val result = withTimeoutOrNull(TIMEOUT_MS) {
                deferred.await()
            }
            if (result != null) {
                return result
            }
            log("WebView bridge: timed out after ${TIMEOUT_MS / 1000}s")
            return FetchResult(
                jsonBody = null,
                fetchedUrl = targetUrl,
                statusCode = -4,
                error = "Timed out after ${TIMEOUT_MS / 1000}s waiting for Reddit JSON via WebView"
            )
        } catch (t: Throwable) {
            log("WebView bridge: exception — ${t.javaClass.simpleName}: ${t.message}")
            return FetchResult(
                jsonBody = null,
                fetchedUrl = targetUrl,
                statusCode = -5,
                error = t.message ?: t.javaClass.simpleName
            )
        } finally {
            withContext(Dispatchers.Main.immediate) {
                runCatching {
                    webView?.apply {
                        stopLoading()
                        removeJavascriptInterface(BRIDGE_NAME)
                        loadUrl("about:blank")
                        clearHistory()
                        removeAllViews()
                        destroy()
                    }
                }
                webView = null
            }
        }
    }

    private fun seedMissingCookiesIfPresent(cookiesFile: File?, log: (String) -> Unit) {
        if (cookiesFile == null || !cookiesFile.exists() || cookiesFile.length() <= 10L) return
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val existingNames = cm.getCookie("https://${RedditFallbackHelpers.OLD_REDDIT_HOST}")
                ?.split(';')
                ?.mapNotNull { it.substringBefore('=').trim().takeIf { n -> n.isNotEmpty() } }
                ?.toSet()
                .orEmpty()
            val text = cookiesFile.readText()
            val cookies = RedditFallbackHelpers.parseNetscapeCookiesForHost(
                text,
                RedditFallbackHelpers.OLD_REDDIT_HOST
            )
            var seeded = 0
            for ((name, value) in cookies) {
                if (name !in existingNames) {
                    cm.setCookie(
                        "https://${RedditFallbackHelpers.OLD_REDDIT_HOST}",
                        "$name=$value; Domain=.reddit.com; Path=/; Secure"
                    )
                    seeded++
                }
            }
            if (seeded > 0) {
                cm.flush()
                log("WebView bridge: seeded $seeded missing cookie(s) from cookies.txt into CookieManager")
            } else {
                log("WebView bridge: CookieManager already holds ${existingNames.size} reddit cookie(s)")
            }
        }.onFailure {
            log("WebView bridge: cookie seed warning — ${it.message}")
        }
    }
}
