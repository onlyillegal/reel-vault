package com.onlyillegal.reelvault.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reels",
    indices = [
        Index(value = ["category", "createdAt"]),
        Index(value = ["sourceUrl"])
    ]
)
data class ReelEntity(
    @PrimaryKey val id: String,
    val category: VaultCategory,
    val sourceUrl: String,
    val platform: String,
    val title: String,
    val localVideoPath: String,
    val thumbPath: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isWatched: Boolean = false,
    val savedToGallery: Boolean = false
)
