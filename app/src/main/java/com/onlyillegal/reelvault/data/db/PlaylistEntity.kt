package com.onlyillegal.reelvault.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "playlists",
    indices = [Index(value = ["category", "createdAt"])]
)
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: VaultCategory,
    val createdAt: Long = System.currentTimeMillis()
)
