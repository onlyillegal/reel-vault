package com.onlyillegal.reelvault.data.db

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "reelId"],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["reelId"])
    ]
)
data class PlaylistItemCrossRef(
    val playlistId: String,
    val reelId: String,
    val position: Int = 0
)
