package com.onlyillegal.reelvault.data.backup

import android.content.Context
import android.net.Uri
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.PlaylistDao
import com.onlyillegal.reelvault.data.db.PlaylistEntity
import com.onlyillegal.reelvault.data.db.PlaylistItemCrossRef
import com.onlyillegal.reelvault.data.db.ReelDao
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.extractor.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BackupMissingItem(
    val sourceUrl: String,
    val title: String,
    val category: VaultCategory
)

data class BackupRestoreResult(
    val updatedExisting: Int,
    val skippedDuplicates: Int,
    val playlistsMerged: Int,
    val mappingsLinked: Int,
    val missingItems: List<BackupMissingItem>
)

/**
 * Local JSON backup & restore via Android Storage Access Framework (SAF).
 * Exports item metadata and custom playlists/mappings only — NEVER exports raw cookie values.
 */
object VaultBackupManager {

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        reelDao: ReelDao,
        playlistDao: PlaylistDao
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val reels = reelDao.getAll()
            val playlists = playlistDao.getAll()
            val crossRefs = playlistDao.getAllCrossRefs()
            val reelUrlById = reels.associate { it.id to it.sourceUrl }

            val itemsArray = JSONArray()
            reels.forEach { r ->
                itemsArray.put(
                    JSONObject()
                        .put("sourceUrl", r.sourceUrl)
                        .put("title", r.title)
                        .put("tags", r.tags)
                        .put("category", r.category.name)
                        .put("isFavorite", r.isFavorite)
                        .put("mediaType", r.mediaType.name)
                        .put("platform", r.platform)
                        .put("durationMs", r.durationMs)
                )
            }

            val playlistsArray = JSONArray()
            playlists.forEach { p ->
                playlistsArray.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("category", p.category.name)
                        .put("createdAt", p.createdAt)
                )
            }

            val mappingsArray = JSONArray()
            crossRefs.forEach { ref ->
                val url = reelUrlById[ref.reelId] ?: return@forEach
                mappingsArray.put(
                    JSONObject()
                        .put("playlistId", ref.playlistId)
                        .put("sourceUrl", url)
                        .put("position", ref.position)
                )
            }

            val root = JSONObject()
                .put("app", "ReelVault")
                .put("version", 1)
                .put("exportedAt", System.currentTimeMillis())
                .put("items", itemsArray)
                .put("playlists", playlistsArray)
                .put("playlistItems", mappingsArray)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IllegalStateException("Could not open backup destination")

            reels.size
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        reelDao: ReelDao,
        playlistDao: PlaylistDao
    ): Result<BackupRestoreResult> = withContext(Dispatchers.IO) {
        runCatching {
            val jsonText = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: throw IllegalStateException("Could not read backup file")

            val root = JSONObject(jsonText)
            val itemsArray = root.optJSONArray("items") ?: JSONArray()
            val playlistsArray = root.optJSONArray("playlists") ?: JSONArray()
            val mappingsArray = root.optJSONArray("playlistItems") ?: JSONArray()

            var updatedExisting = 0
            var skippedDuplicates = 0
            val missing = LinkedHashMap<String, BackupMissingItem>()

            for (i in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(i) ?: continue
                val url = obj.optString("sourceUrl").trim()
                if (!UrlUtils.isValidHttpUrl(url)) continue
                val title = obj.optString("title").trim()
                val tags = obj.optString("tags").trim()
                val category = runCatching {
                    VaultCategory.valueOf(obj.optString("category", VaultCategory.SFW.name))
                }.getOrDefault(VaultCategory.SFW)
                val isFavorite = obj.optBoolean("isFavorite", false)
                // Touch mediaType/platform/durationMs fields safely for forward compat
                runCatching { MediaType.valueOf(obj.optString("mediaType", MediaType.VIDEO.name)) }

                val existing = reelDao.findBySourceUrl(url)
                if (existing != null) {
                    val newTitle = if (title.isNotBlank()) title else existing.title
                    val mergedTags = mergeTags(existing.tags, tags)
                    val newFav = existing.isFavorite || isFavorite
                    val changed = newTitle != existing.title || mergedTags != existing.tags || newFav != existing.isFavorite
                    if (changed) {
                        reelDao.update(
                            existing.copy(
                                title = newTitle,
                                tags = mergedTags,
                                isFavorite = newFav
                            )
                        )
                        updatedExisting++
                    } else {
                        skippedDuplicates++
                    }
                } else {
                    if (!missing.containsKey(url)) {
                        missing[url] = BackupMissingItem(
                            sourceUrl = url,
                            title = title.ifBlank { UrlUtils.inferPlatform(url) },
                            category = category
                        )
                    }
                }
            }

            // Merge playlists by (category, lowercase name)
            val localPlaylists = playlistDao.getAll().toMutableList()
            val playlistIdRemap = HashMap<String, String>()
            var playlistsMerged = 0

            for (i in 0 until playlistsArray.length()) {
                val obj = playlistsArray.optJSONObject(i) ?: continue
                val oldId = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (oldId.isBlank() || name.isBlank()) continue
                val category = runCatching {
                    VaultCategory.valueOf(obj.optString("category", VaultCategory.SFW.name))
                }.getOrDefault(VaultCategory.SFW)
                val createdAt = obj.optLong("createdAt", System.currentTimeMillis())

                val match = localPlaylists.firstOrNull {
                    it.category == category && it.name.equals(name, ignoreCase = true)
                }
                if (match != null) {
                    playlistIdRemap[oldId] = match.id
                } else {
                    val newId = if (localPlaylists.none { it.id == oldId }) oldId else UUID.randomUUID().toString()
                    val created = PlaylistEntity(
                        id = newId,
                        name = name,
                        category = category,
                        createdAt = createdAt
                    )
                    playlistDao.insertPlaylist(created)
                    localPlaylists.add(created)
                    playlistIdRemap[oldId] = newId
                    playlistsMerged++
                }
            }

            var mappingsLinked = 0
            val refsToInsert = mutableListOf<PlaylistItemCrossRef>()
            for (i in 0 until mappingsArray.length()) {
                val obj = mappingsArray.optJSONObject(i) ?: continue
                val oldPlaylistId = obj.optString("playlistId").trim()
                val url = obj.optString("sourceUrl").trim()
                val position = obj.optInt("position", i)
                val mappedPlaylistId = playlistIdRemap[oldPlaylistId] ?: continue
                val reel = reelDao.findBySourceUrl(url) ?: continue
                refsToInsert.add(
                    PlaylistItemCrossRef(
                        playlistId = mappedPlaylistId,
                        reelId = reel.id,
                        position = position
                    )
                )
                mappingsLinked++
            }
            if (refsToInsert.isNotEmpty()) {
                playlistDao.insertCrossRefs(refsToInsert)
            }

            BackupRestoreResult(
                updatedExisting = updatedExisting,
                skippedDuplicates = skippedDuplicates,
                playlistsMerged = playlistsMerged,
                mappingsLinked = mappingsLinked,
                missingItems = missing.values.toList()
            )
        }
    }

    private fun mergeTags(existing: String, incoming: String): String {
        val merged = LinkedHashSet<String>()
        existing.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach { merged.add(it) }
        incoming.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach { merged.add(it) }
        return merged.joinToString(", ")
    }
}
