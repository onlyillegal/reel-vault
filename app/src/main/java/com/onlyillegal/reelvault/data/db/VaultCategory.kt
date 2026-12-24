package com.onlyillegal.reelvault.data.db

enum class VaultCategory {
    SFW,
    NSFW;

    fun opposite(): VaultCategory = if (this == SFW) NSFW else SFW
}

enum class MediaType {
    VIDEO,
    PHOTO
}

enum class MediaFilter {
    ALL,
    VIDEOS,
    PHOTOS
}

enum class DownloadStatus {
    QUEUED,
    EXTRACTING,
    DOWNLOADING,
    COMPLETED,
    FAILED
}
