package com.onlyillegal.reelvault.data.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.PlaylistDao
import com.onlyillegal.reelvault.data.db.ReelDao
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

data class StorageUsage(
    val sfwBytes: Long,
    val sfwVideoCount: Int,
    val sfwPhotoCount: Int,
    val nsfwBytes: Long,
    val nsfwVideoCount: Int,
    val nsfwPhotoCount: Int,
    val musicBytes: Long = 0L,
    val musicTrackCount: Int = 0,
    val tempBytes: Long
) {
    val sfwCount: Int get() = sfwVideoCount + sfwPhotoCount
    val nsfwCount: Int get() = nsfwVideoCount + nsfwPhotoCount
    val totalBytes: Long get() = sfwBytes + nsfwBytes + musicBytes + tempBytes
}

data class OrphanCleanupResult(
    val deletedFiles: Int,
    val removedRows: Int,
    val freedBytes: Long
)

/**
 * Manages strictly gallery-invisible app-private storage inside filesDir/vault/.
 * Preserves exact original downloaded quality for videos, photos, and multi-photo carousels.
 * Zero writes occur to MediaStore, DCIM, or Movies unless the user explicitly exports.
 */
class VaultStorageManager(private val context: Context) {

    val vaultRoot: File
        get() = File(context.filesDir, "vault").also { ensureDir(it) }

    val sfwDir: File
        get() = File(vaultRoot, "sfw").also { ensureDir(it) }

    val nsfwDir: File
        get() = File(vaultRoot, "nsfw").also { ensureDir(it) }

    val musicDir: File
        get() = File(vaultRoot, "music").also { ensureDir(it) }

    val tempDir: File
        get() = File(vaultRoot, "tmp").also { ensureDir(it) }

    val cookiesFile: File
        get() = File(vaultRoot, "cookies.txt")

    init {
        ensureVaultStructure()
    }

    private fun ensureVaultStructure() {
        ensureDir(vaultRoot)
        ensureDir(sfwDir)
        ensureDir(nsfwDir)
        ensureDir(musicDir)
        ensureDir(File(sfwDir, ".thumbs"))
        ensureDir(File(nsfwDir, ".thumbs"))
        ensureDir(File(musicDir, ".thumbs"))
        ensureDir(tempDir)
        val noMedia = File(vaultRoot, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
    }

    private fun ensureDir(dir: File): File {
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun categoryDir(category: VaultCategory): File = when (category) {
        VaultCategory.SFW -> sfwDir
        VaultCategory.NSFW -> nsfwDir
        VaultCategory.MUSIC -> musicDir
    }

    fun thumbsDir(category: VaultCategory): File =
        File(categoryDir(category), ".thumbs").also { ensureDir(it) }

    fun videoFileFor(category: VaultCategory, id: String, ext: String = "mp4"): File =
        File(categoryDir(category), "$id.${ext.lowercase().ifBlank { "mp4" }}")

    fun audioFileFor(category: VaultCategory, id: String, ext: String = "m4a"): File =
        File(categoryDir(category), "$id.${ext.lowercase().ifBlank { "m4a" }}")

    fun photoFileFor(category: VaultCategory, id: String, index: Int = 0, ext: String = "jpg"): File {
        val cleanExt = ext.lowercase().ifBlank { "jpg" }
        val suffix = if (index == 0) "" else "_$index"
        return File(categoryDir(category), "$id$suffix.$cleanExt")
    }

    fun thumbFileFor(category: VaultCategory, id: String): File =
        File(thumbsDir(category), "$id.jpg")

    fun hasCookies(): Boolean = cookiesFile.exists() && cookiesFile.length() > 10L

    fun readCookies(): String = if (cookiesFile.exists()) cookiesFile.readText() else ""

    fun saveCookies(content: String) {
        ensureVaultStructure()
        cookiesFile.writeText(content)
    }

    fun clearCookies() {
        if (cookiesFile.exists()) cookiesFile.delete()
    }

    /**
     * Atomically moves all media files (video, single photo, or carousel slides) and thumbnail
     * between sfw/ and nsfw/ directories. Returns (newPrimaryPath, newThumbPath, newCarouselPaths).
     */
    suspend fun moveClipFiles(
        entity: ReelEntity,
        targetCategory: VaultCategory
    ): Triple<String, String, String> = withContext(Dispatchers.IO) {
        val targetDir = categoryDir(targetCategory)
        val srcPaths = entity.allMediaPaths()
        val movedPaths = srcPaths.map { path ->
            val src = File(path)
            val dst = File(targetDir, src.name)
            moveFileSafely(src, dst)
            dst.absolutePath
        }

        val srcThumb = File(entity.thumbPath)
        val dstThumb = if (entity.mediaType == MediaType.PHOTO && entity.thumbPath == entity.localVideoPath) {
            File(movedPaths.firstOrNull() ?: entity.thumbPath)
        } else {
            thumbFileFor(targetCategory, entity.id).also { dst ->
                if (srcThumb.exists()) moveFileSafely(srcThumb, dst)
            }
        }

        val newPrimary = movedPaths.firstOrNull() ?: entity.localVideoPath
        val newCarousel = if (movedPaths.size > 1) movedPaths.joinToString("|") else ""
        Triple(newPrimary, dstThumb.absolutePath, newCarousel)
    }

    private fun moveFileSafely(src: File, dst: File) {
        if (!src.exists() || src.absolutePath == dst.absolutePath) return
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    suspend fun deleteClipFiles(entity: ReelEntity) = withContext(Dispatchers.IO) {
        entity.allMediaPaths().forEach { path ->
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        runCatching { File(entity.thumbPath).takeIf { it.exists() }?.delete() }
    }

    suspend fun clearCategoryFiles(category: VaultCategory) = withContext(Dispatchers.IO) {
        val dir = categoryDir(category)
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name == ".thumbs") {
                child.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
            } else {
                runCatching { child.deleteRecursively() }
            }
        }
        ensureDir(File(dir, ".thumbs"))
    }

    suspend fun clearTempFiles(): Long = withContext(Dispatchers.IO) {
        val freed = directorySize(tempDir)
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
        freed
    }

    suspend fun calculateStorageUsage(): StorageUsage = withContext(Dispatchers.IO) {
        val videoExts = setOf("mp4", "mkv", "webm", "mov", "m4v")
        val photoExts = setOf("jpg", "jpeg", "png", "webp", "heic", "gif")
        val audioExts = setOf("m4a", "mp3", "aac", "ogg", "opus", "flac", "wav", "weba")

        val sfwFiles = sfwDir.listFiles { f -> f.isFile } ?: emptyArray()
        val nsfwFiles = nsfwDir.listFiles { f -> f.isFile } ?: emptyArray()
        val musicFiles = musicDir.listFiles { f -> f.isFile } ?: emptyArray()

        StorageUsage(
            sfwBytes = directorySize(sfwDir),
            sfwVideoCount = sfwFiles.count { it.extension.lowercase() in videoExts },
            sfwPhotoCount = sfwFiles.count { it.extension.lowercase() in photoExts },
            nsfwBytes = directorySize(nsfwDir),
            nsfwVideoCount = nsfwFiles.count { it.extension.lowercase() in videoExts },
            nsfwPhotoCount = nsfwFiles.count { it.extension.lowercase() in photoExts },
            musicBytes = directorySize(musicDir),
            musicTrackCount = musicFiles.count { it.extension.lowercase() in audioExts || it.name != ".nomedia" },
            tempBytes = directorySize(tempDir)
        )
    }

    /**
     * Removes unreferenced media/thumb files inside sfw/nsfw/music dirs and deletes Room rows
     * whose underlying local media files are missing on disk.
     */
    suspend fun cleanOrphanedFiles(
        reelDao: ReelDao,
        playlistDao: PlaylistDao
    ): OrphanCleanupResult = withContext(Dispatchers.IO) {
        val allRows = reelDao.getAll()
        val referenced = HashSet<String>(allRows.size * 3)
        allRows.forEach { entity ->
            entity.allMediaPaths().forEach { path ->
                if (path.isNotBlank()) {
                    referenced.add(path)
                    runCatching { File(path).canonicalPath }.getOrNull()?.let { referenced.add(it) }
                }
            }
            if (entity.thumbPath.isNotBlank()) {
                referenced.add(entity.thumbPath)
                runCatching { File(entity.thumbPath).canonicalPath }.getOrNull()?.let { referenced.add(it) }
            }
        }

        var deletedFiles = 0
        var freedBytes = 0L
        listOf(sfwDir, nsfwDir, musicDir).forEach { root ->
            if (!root.exists()) return@forEach
            root.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.forEach { file ->
                val canon = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                if (file.absolutePath !in referenced && canon !in referenced) {
                    val size = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        deletedFiles++
                        freedBytes += size
                    }
                }
            }
        }

        val missingIds = mutableListOf<String>()
        allRows.forEach { entity ->
            val anyExists = entity.allMediaPaths().any { path ->
                path.isNotBlank() && File(path).let { it.exists() && it.length() > 0L }
            }
            if (!anyExists) {
                missingIds.add(entity.id)
            }
        }
        if (missingIds.isNotEmpty()) {
            playlistDao.removeReelsFromAllPlaylists(missingIds)
            reelDao.deleteByIds(missingIds)
        }

        OrphanCleanupResult(
            deletedFiles = deletedFiles,
            removedRows = missingIds.size,
            freedBytes = freedBytes
        )
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Generates a cached JPEG thumbnail for videos if yt-dlp did not produce one.
     */
    suspend fun generateThumbnailIfNeeded(videoFile: File, targetThumb: File): File =
        withContext(Dispatchers.IO) {
            if (targetThumb.exists() && targetThumb.length() > 1024L) {
                return@withContext targetThumb
            }
            targetThumb.parentFile?.mkdirs()
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoFile.absolutePath)
                val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L)
                if (frame != null) {
                    FileOutputStream(targetThumb).use { out ->
                        frame.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    }
                    frame.recycle()
                }
            } catch (_: Throwable) {
                // Best-effort thumbnail
            } finally {
                runCatching { retriever.release() }
            }
            targetThumb
        }

    fun readDurationMs(videoFile: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun readVideoDimensions(videoFile: File): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) h to w else w to h
        } catch (_: Throwable) {
            0 to 0
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Exports the exact untouched original file(s) of a video, photo, or carousel to MediaStore.
     * Videos go to Movies/ReelVault; Photos go to Pictures/ReelVault. Zero re-encoding or compression.
     */
    suspend fun exportMediaToGallery(entity: ReelEntity): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val paths = entity.allMediaPaths().filter { File(it).exists() }
            require(paths.isNotEmpty()) { "Media file not found in vault" }

            var exported = 0
            paths.forEachIndexed { idx, path ->
                val src = File(path)
                val isVideo = entity.mediaType == MediaType.VIDEO ||
                    src.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov", "m4v")
                val baseName = sanitizeFilename(
                    if (entity.category == VaultCategory.NSFW) "vault_clip_${entity.id.take(8)}"
                    else entity.title.ifBlank { "reel_${entity.id.take(8)}" }
                )
                val slideSuffix = if (paths.size > 1) "_${idx + 1}" else ""
                val ext = src.extension.lowercase().ifBlank { if (isVideo) "mp4" else "jpg" }
                val displayName = "${baseName}${slideSuffix}_${entity.id.take(6)}.$ext"
                val mimeType = resolveMimeType(ext, isVideo)

                if (isVideo) {
                    exportRawVideo(src, displayName, mimeType)
                } else {
                    exportRawImage(src, displayName, mimeType)
                }
                exported++
            }
            exported
        }
    }

    /**
     * Exports a single untouched photo file (e.g., current slide in carousel viewer).
     */
    suspend fun exportSinglePhotoToGallery(entity: ReelEntity, slidePath: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(slidePath)
                require(src.exists()) { "Photo file not found in vault" }
                val ext = src.extension.lowercase().ifBlank { "jpg" }
                val baseName = sanitizeFilename(
                    if (entity.category == VaultCategory.NSFW) "vault_photo_${entity.id.take(8)}"
                    else entity.title.ifBlank { "photo_${entity.id.take(8)}" }
                )
                val displayName = "${baseName}_${System.currentTimeMillis() % 10000}.$ext"
                exportRawImage(src, displayName, resolveMimeType(ext, isVideo = false))
            }
        }

    /**
     * Exports freshly extracted temp media files straight into public MediaStore
     * (Movies/ReelVault, Pictures/ReelVault, or Music/ReelVault) without touching the Vault DB.
     */
    suspend fun exportExtractedFilesToGallery(
        files: List<File>,
        mediaType: MediaType,
        title: String,
        id: String
    ): Result<List<Pair<Uri, String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val validFiles = files.filter { it.exists() && it.length() > 0L }
            require(validFiles.isNotEmpty()) { "No downloaded media files to export" }
            val videoExts = setOf("mp4", "mkv", "webm", "mov", "m4v")
            val audioExts = setOf("m4a", "mp3", "aac", "ogg", "opus", "flac", "wav", "weba")
            val baseName = sanitizeFilename(title.ifBlank { "reel_${id.take(8)}" })

            validFiles.mapIndexed { idx, src ->
                val ext = src.extension.lowercase().ifBlank {
                    when (mediaType) {
                        MediaType.VIDEO -> "mp4"
                        MediaType.AUDIO -> "m4a"
                        MediaType.PHOTO -> "jpg"
                    }
                }
                val isAudio = mediaType == MediaType.AUDIO || ext in audioExts
                val isVideo = !isAudio && (mediaType == MediaType.VIDEO || ext in videoExts)
                val slideSuffix = if (validFiles.size > 1) "_${idx + 1}" else ""
                val displayName = "${baseName}${slideSuffix}_${id.take(6)}.$ext"
                val mimeType = resolveMimeType(ext, isVideo = isVideo, isAudio = isAudio)

                val uri = when {
                    isAudio -> exportRawAudio(src, displayName, mimeType)
                    isVideo -> exportRawVideo(src, displayName, mimeType)
                    else -> exportRawImage(src, displayName, mimeType)
                }
                uri to mimeType
            }
        }
    }

    private fun exportRawAudio(src: File, displayName: String, mimeType: String): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/ReelVault")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore audio entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { it.copyTo(out, bufferSize = 64 * 1024) }
                } ?: error("Could not open MediaStore audio output stream")
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
                    null,
                    null
                )
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val musicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "ReelVault"
            ).apply { mkdirs() }
            val outFile = File(musicDir, displayName)
            src.copyTo(outFile, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            Uri.fromFile(outFile)
        }
    }

    private fun exportRawVideo(src: File, displayName: String, mimeType: String): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ReelVault")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore video entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { it.copyTo(out, bufferSize = 64 * 1024) }
                } ?: error("Could not open MediaStore output stream")
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null,
                    null
                )
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "ReelVault"
            ).apply { mkdirs() }
            val outFile = File(moviesDir, displayName)
            src.copyTo(outFile, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            Uri.fromFile(outFile)
        }
    }

    private fun exportRawImage(src: File, displayName: String, mimeType: String): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ReelVault")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore image entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { it.copyTo(out, bufferSize = 64 * 1024) }
                } ?: error("Could not open MediaStore output stream")
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                    null,
                    null
                )
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val picsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "ReelVault"
            ).apply { mkdirs() }
            val outFile = File(picsDir, displayName)
            src.copyTo(outFile, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            Uri.fromFile(outFile)
        }
    }

    private fun resolveMimeType(ext: String, isVideo: Boolean, isAudio: Boolean = false): String = when (ext.lowercase()) {
        "mp4", "m4v" -> if (isAudio) "audio/mp4" else "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> if (isAudio) "audio/webm" else "video/webm"
        "mov" -> "video/quicktime"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "weba" -> "audio/webm"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        else -> when {
            isAudio -> "audio/mp4"
            isVideo -> "video/mp4"
            else -> "image/jpeg"
        }
    }

    /**
     * Captures the video frame at [positionMs] and exports it as a lossless PNG into Pictures/ReelVault.
     */
    suspend fun saveCurrentFramePng(entity: ReelEntity, positionMs: Long): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(entity.localVideoPath)
                require(src.exists()) { "Video file not found" }

                val retriever = MediaMetadataRetriever()
                val bitmap = try {
                    retriever.setDataSource(src.absolutePath)
                    retriever.getFrameAtTime(
                        positionMs.coerceAtLeast(0L) * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST
                    ) ?: retriever.getFrameAtTime(0L)
                        ?: error("Could not decode video frame")
                } finally {
                    runCatching { retriever.release() }
                }

                try {
                    val name = "frame_${entity.id.take(8)}_${positionMs}.png"
                    val tmpPng = File(tempDir, name)
                    FileOutputStream(tmpPng).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    try {
                        exportRawImage(tmpPng, name, "image/png")
                    } finally {
                        tmpPng.delete()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        }

    /**
     * Remuxes the audio track of a local vault video directly to an offline .m4a file
     * and publishes it under Music/ReelVault using MediaExtractor + MediaMuxer.
     */
    suspend fun extractAudioM4a(entity: ReelEntity): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(entity.localVideoPath)
            require(src.exists()) { "Video file not found" }

            val tmpAudio = File(tempDir, "audio_${entity.id.take(8)}_${System.currentTimeMillis()}.m4a")
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(src.absolutePath)
                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = format
                        break
                    }
                }
                require(audioTrackIndex >= 0 && audioFormat != null) {
                    "This video has no audio track"
                }

                extractor.selectTrack(audioTrackIndex)
                muxer = MediaMuxer(tmpAudio.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val outTrack = muxer.addTrack(audioFormat)
                muxer.start()

                val maxBuf = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
                } else {
                    256 * 1024
                }
                val buffer = ByteBuffer.allocate(maxBuf)
                val info = MediaCodec.BufferInfo()

                while (true) {
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(outTrack, buffer, info)
                    extractor.advance()
                }
                muxer.stop()
                muxer.release()
                muxer = null

                val safeName = sanitizeFilename(
                    if (entity.category == VaultCategory.NSFW) "audio_${entity.id.take(8)}"
                    else entity.title.ifBlank { "audio_${entity.id.take(8)}" }
                )
                val displayName = "${safeName}_${entity.id.take(6)}.m4a"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/ReelVault")
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create MediaStore audio entry")
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            FileInputStream(tmpAudio).use { it.copyTo(out) }
                        } ?: error("Could not write extracted audio")
                        resolver.update(
                            uri,
                            ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
                            null,
                            null
                        )
                        uri
                    } catch (t: Throwable) {
                        resolver.delete(uri, null, null)
                        throw t
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val musicDir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                        "ReelVault"
                    ).apply { mkdirs() }
                    val outFile = File(musicDir, displayName)
                    tmpAudio.copyTo(outFile, overwrite = true)
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(outFile.absolutePath),
                        arrayOf("audio/mp4"),
                        null
                    )
                    Uri.fromFile(outFile)
                }
            } finally {
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
                runCatching { tmpAudio.delete() }
            }
        }
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]+"), "_").trim('_')
        return cleaned.take(48).ifBlank { "reel" }
    }
}
