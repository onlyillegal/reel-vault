package com.onlyillegal.reelvault.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reels",
    indices = [
        Index(value = ["category", "createdAt"]),
        Index(value = ["category", "mediaType", "createdAt"]),
        Index(value = ["sourceUrl"])
    ]
)
data class ReelEntity(
    @PrimaryKey val id: String,
    val category: VaultCategory,
    val sourceUrl: String,
    val platform: String,
    val title: String,
    val localVideoPath: String, // Primary media file path (video or first photo for backward compat)
    val thumbPath: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isWatched: Boolean = false,
    val savedToGallery: Boolean = false,
    val mediaType: MediaType = MediaType.VIDEO,
    /**
     * Pipe-delimited absolute file paths for multi-photo carousels (empty for single videos/photos).
     */
    val carouselPaths: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val lastPositionMs: Long = 0L
) {
    fun allMediaPaths(): List<String> {
        return if (carouselPaths.isNotBlank()) {
            carouselPaths.split('|').filter { it.isNotBlank() }
        } else {
            listOf(localVideoPath)
        }
    }

    val isCarousel: Boolean
        get() = carouselPaths.isNotBlank() && carouselPaths.split('|').count { it.isNotBlank() } > 1

    val slideCount: Int
        get() = allMediaPaths().size

    /**
     * Horizontal videos (width > height) are classified as Long/Video; vertical/square as Short.
     */
    val isLongVideo: Boolean
        get() = mediaType == MediaType.VIDEO && width > 0 && height > 0 && width > height

    val isShortVideo: Boolean
        get() = mediaType == MediaType.VIDEO && !isLongVideo
}
