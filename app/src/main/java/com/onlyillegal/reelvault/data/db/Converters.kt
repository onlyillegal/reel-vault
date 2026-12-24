package com.onlyillegal.reelvault.data.db

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromVaultCategory(value: VaultCategory): String = value.name

    @TypeConverter
    fun toVaultCategory(value: String): VaultCategory =
        runCatching { VaultCategory.valueOf(value) }.getOrDefault(VaultCategory.SFW)

    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType =
        runCatching { MediaType.valueOf(value) }.getOrDefault(MediaType.VIDEO)

    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.QUEUED)
}
