package com.onlyillegal.reelvault.data.db

enum class VaultCategory {
    SFW,
    NSFW,
    MUSIC;

    fun opposite(): VaultCategory = when (this) {
        SFW -> NSFW
        NSFW -> SFW
        MUSIC -> MUSIC
    }
}

enum class MediaType {
    VIDEO,
    PHOTO,
    AUDIO
}

enum class MediaFilter {
    ALL,
    SHORTS,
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
