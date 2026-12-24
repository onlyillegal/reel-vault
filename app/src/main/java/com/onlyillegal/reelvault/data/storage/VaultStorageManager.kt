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
    val sfwCount: Int,
    val nsfwBytes: Long,
    val nsfwCount: Int,
    val tempBytes: Long
) {
    val totalBytes: Long get() = sfwBytes + nsfwBytes + tempBytes
}

/**
 * Manages strictly gallery-invisible app-private storage inside filesDir/vault/.
 * Zero writes occur to MediaStore, DCIM, or Movies unless the user explicitly exports.
 */
class VaultStorageManager(private val context: Context) {

    val vaultRoot: File
        get() = File(context.filesDir, "vault").also { ensureDir(it) }

    val sfwDir: File
        get() = File(vaultRoot, "sfw").also { ensureDir(it) }

    val nsfwDir: File
        get() = File(vaultRoot, "nsfw").also { ensureDir(it) }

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
        ensureDir(File(sfwDir, ".thumbs"))
        ensureDir(File(nsfwDir, ".thumbs"))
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

    fun categoryDir(category: VaultCategory): File =
        if (category == VaultCategory.SFW) sfwDir else nsfwDir

    fun thumbsDir(category: VaultCategory): File =
        File(categoryDir(category), ".thumbs").also { ensureDir(it) }

    fun videoFileFor(category: VaultCategory, id: String): File =
        File(categoryDir(category), "$id.mp4")

    fun thumbFileFor(category: VaultCategory, id: String): File =
        File(thumbsDir(category), "$id.jpg")

    fun hasCookies(): Boolean = cookiesFile.exists() && cookiesFile.length() > 10L

    fun saveCookies(content: String) {
        ensureVaultStructure()
        cookiesFile.writeText(content)
    }

    fun clearCookies() {
        if (cookiesFile.exists()) cookiesFile.delete()
    }

    /**
     * Atomically moves video and thumbnail files between sfw/ and nsfw/ directories.
     */
    suspend fun moveClipFiles(
        entity: ReelEntity,
        targetCategory: VaultCategory
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val srcVideo = File(entity.localVideoPath)
        val dstVideo = videoFileFor(targetCategory, entity.id)
        moveFileSafely(srcVideo, dstVideo)

        val srcThumb = File(entity.thumbPath)
        val dstThumb = thumbFileFor(targetCategory, entity.id)
        if (srcThumb.exists()) {
            moveFileSafely(srcThumb, dstThumb)
        }
        dstVideo.absolutePath to dstThumb.absolutePath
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
        runCatching { File(entity.localVideoPath).takeIf { it.exists() }?.delete() }
        runCatching { File(entity.thumbPath).takeIf { it.exists() }?.delete() }
    }

    suspend fun clearTempFiles(): Long = withContext(Dispatchers.IO) {
        val freed = directorySize(tempDir)
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
        freed
    }

    suspend fun calculateStorageUsage(): StorageUsage = withContext(Dispatchers.IO) {
        val sfwFiles = sfwDir.listFiles { f -> f.isFile && f.extension.equals("mp4", true) } ?: emptyArray()
        val nsfwFiles = nsfwDir.listFiles { f -> f.isFile && f.extension.equals("mp4", true) } ?: emptyArray()
        StorageUsage(
            sfwBytes = directorySize(sfwDir),
            sfwCount = sfwFiles.size,
            nsfwBytes = directorySize(nsfwDir),
            nsfwCount = nsfwFiles.size,
            tempBytes = directorySize(tempDir)
        )
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Generates a cached JPEG thumbnail if yt-dlp did not produce one (e.g., direct .mp4 URL).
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
                        frame.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                    frame.recycle()
                }
            } catch (_: Throwable) {
                // Thumbnail extraction is best-effort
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

    /**
     * Explicitly copies an offline vault video to public MediaStore (Movies/ReelVault/).
     * Uses IS_PENDING on API 29+ requiring zero storage permissions.
     */
    suspend fun exportVideoToGallery(entity: ReelEntity): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(entity.localVideoPath)
            require(src.exists()) { "Video file not found in vault" }

            val safeName = sanitizeFilename(
                if (entity.category == VaultCategory.NSFW) "vault_clip_${entity.id.take(8)}"
                else entity.title.ifBlank { "reel_${entity.id.take(8)}" }
            )
            val displayName = "${safeName}_${entity.id.take(6)}.mp4"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ReelVault")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create MediaStore video entry")

                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(src).use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                    } ?: error("Could not open MediaStore output stream")

                    val complete = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, complete, null, null)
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
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf("video/mp4"),
                    null
                )
                Uri.fromFile(outFile)
            }
        }
    }

    /**
     * Captures the video frame at [positionMs] and exports it as a PNG into Pictures/ReelVault.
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
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val resolver = context.contentResolver
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, name)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ReelVault")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            ?: error("Could not create MediaStore image entry")
                        try {
                            resolver.openOutputStream(uri)?.use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            } ?: error("Could not write frame PNG")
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
                        val outFile = File(picsDir, name)
                        FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        MediaScannerConnection.scanFile(
                            context,
                            arrayOf(outFile.absolutePath),
                            arrayOf("image/png"),
                            null
                        )
                        Uri.fromFile(outFile)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        }

    /**
     * Remuxes the audio track of a local vault .mp4 directly to an offline .m4a file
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
