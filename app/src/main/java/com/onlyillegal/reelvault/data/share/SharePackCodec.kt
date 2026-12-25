package com.onlyillegal.reelvault.data.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Base64
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class SharePackItem(
    val sourceUrl: String,
    val title: String,
    val category: VaultCategory
)

/**
 * Offline GZIP + URL-safe Base64 pack codec prefixed with "RV1:".
 * Encodes only sourceUrl, title, and category — never cookies or local paths.
 */
object SharePackCodec {
    const val PREFIX = "RV1:"
    private val PACK_REGEX = Regex("""RV1:[A-Za-z0-9\-_]+""")

    fun extractPackCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return PACK_REGEX.find(raw.trim())?.value
    }

    fun isPackCode(raw: String?): Boolean = extractPackCode(raw) != null

    fun encode(items: List<ReelEntity>): String {
        val array = JSONArray()
        items.forEach { item ->
            if (!UrlUtils.isValidHttpUrl(item.sourceUrl)) return@forEach
            val obj = JSONObject()
                .put("u", item.sourceUrl.trim())
                .put("t", item.title.take(120))
                .put("c", item.category.name)
            array.put(obj)
        }
        val rawBytes = array.toString().toByteArray(Charsets.UTF_8)
        val compressed = ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { gzip ->
                gzip.write(rawBytes)
            }
            out.toByteArray()
        }
        val encoded = Base64.encodeToString(
            compressed,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$PREFIX$encoded"
    }

    fun decode(raw: String): Result<List<SharePackItem>> = runCatching {
        val token = extractPackCode(raw)
            ?: throw IllegalArgumentException("Invalid RV1 pack code")
        val payload = token.removePrefix(PREFIX)
        val compressed = Base64.decode(
            payload,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val jsonText = GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val array = JSONArray(jsonText)
        val result = ArrayList<SharePackItem>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optString("u").trim()
            if (!UrlUtils.isValidHttpUrl(url) || !seen.add(url)) continue
            val title = obj.optString("t").trim().ifBlank { UrlUtils.inferPlatform(url) }
            val catName = obj.optString("c", VaultCategory.SFW.name)
            val category = runCatching { VaultCategory.valueOf(catName) }.getOrDefault(VaultCategory.SFW)
            result.add(SharePackItem(sourceUrl = url, title = title, category = category))
        }
        if (result.isEmpty()) {
            throw IllegalArgumentException("Pack code contains no valid links")
        }
        result
    }

    fun copyAndShare(context: Context, code: String, count: Int) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("ReelVault Pack", code))

        val label = if (count == 1) "1 item" else "$count items"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "ReelVault Pack ($label)")
            putExtra(Intent.EXTRA_TEXT, code)
        }
        val chooser = Intent.createChooser(shareIntent, "Share Pack Code ($label)").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
