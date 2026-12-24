package com.onlyillegal.reelvault.ui.screens

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.onlyillegal.reelvault.ReelVaultApp
import com.onlyillegal.reelvault.ui.components.LiquidGlassIconButton
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.theme.ReelVaultTheme
import com.onlyillegal.reelvault.ui.theme.VaultColors

class WebViewCookieActivity : ComponentActivity() {

    private val siteTargets = listOf(
        "Reddit" to "https://www.reddit.com/login/",
        "Instagram" to "https://www.instagram.com/accounts/login/",
        "YouTube" to "https://accounts.google.com/",
        "X" to "https://x.com/i/flow/login"
    )

    private val cookieDomains = listOf(
        "https://www.reddit.com" to ".reddit.com",
        "https://old.reddit.com" to ".reddit.com",
        "https://oauth.reddit.com" to ".reddit.com",
        "https://www.instagram.com" to ".instagram.com",
        "https://i.instagram.com" to ".instagram.com",
        "https://www.youtube.com" to ".youtube.com",
        "https://m.youtube.com" to ".youtube.com",
        "https://accounts.google.com" to ".google.com",
        "https://x.com" to ".x.com",
        "https://twitter.com" to ".twitter.com"
    )

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        var webViewRef: WebView? = null

        setContent {
            ReelVaultTheme {
                var activeSite by remember { mutableStateOf(siteTargets.first().second) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(VaultColors.PitchBlack)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidGlassIconButton(
                            onClick = { finish() },
                            size = 38.dp,
                            fillColor = VaultColors.GlassFillSubtle
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = VaultColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Session Login",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        LiquidGlassSurface(
                            modifier = Modifier
                                .height(38.dp)
                                .clickable {
                                    val count = exportCookiesToVault(cookieManager)
                                    Toast.makeText(
                                        applicationContext,
                                        if (count > 0) "Saved $count cookies" else "No cookies found yet",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    if (count > 0) finish()
                                },
                            shape = RoundedCornerShape(19.dp),
                            fillColor = Color(0xE6FFFFFF),
                            borderColor = Color.Transparent,
                            specularAlpha = 0f,
                            blurRadiusPx = 0f
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = null,
                                    tint = VaultColors.PitchBlack,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Save",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = VaultColors.PitchBlack
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        siteTargets.forEach { (name, url) ->
                            val selected = activeSite == url
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .height(32.dp)
                                    .clickable {
                                        activeSite = url
                                        webViewRef?.loadUrl(url)
                                    },
                                shape = RoundedCornerShape(16.dp),
                                fillColor = if (selected) VaultColors.GlassFillStrong else VaultColors.GlassFillSubtle,
                                borderColor = if (selected) VaultColors.GlassBorderSpecular else VaultColors.GlassBorder,
                                blurRadiusPx = 0f
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) VaultColors.TextPrimary else VaultColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    cookieManager.setAcceptThirdPartyCookies(this, true)
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean = false
                                    }
                                    loadUrl(activeSite)
                                    webViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    private fun exportCookiesToVault(cookieManager: CookieManager): Int {
        cookieManager.flush()
        val lines = LinkedHashSet<String>()
        lines.add("# Netscape HTTP Cookie File")
        lines.add("# Exported locally by ReelVault")
        val expiry = (System.currentTimeMillis() / 1000L) + (365L * 24L * 3600L)
        var cookieCount = 0

        for ((url, domain) in cookieDomains) {
            val raw = cookieManager.getCookie(url) ?: continue
            val parts = raw.split(';')
            for (part in parts) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isEmpty()) continue
                val line = "$domain\tTRUE\t/\tTRUE\t$expiry\t$name\t$value"
                if (lines.add(line)) {
                    cookieCount++
                }
            }
        }

        if (cookieCount > 0) {
            val app = application as ReelVaultApp
            val content = lines.joinToString("\n") + "\n"
            app.secureCookieStore.saveCookies(content)
            app.storageManager.saveCookies(content)
        }
        return cookieCount
    }
}
