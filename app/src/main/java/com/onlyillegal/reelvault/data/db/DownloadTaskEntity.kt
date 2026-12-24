package com.onlyillegal.reelvault.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "download_tasks",
    indices = [Index(value = ["status", "createdAt"])]
)
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val url: String,
    val category: VaultCategory,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val etaSeconds: Long = 0L,
    val title: String = "",
    val platform: String = "",
    val errorMessage: String? = null,
    val errorLog: String? = null,
    val workId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
