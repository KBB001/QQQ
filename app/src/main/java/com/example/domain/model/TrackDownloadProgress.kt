package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class TrackDownloadProgress(
    val trackId: String,
    val title: String,
    val fraction: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L
) {
    val percent: Int
        get() = (fraction.coerceIn(0f, 1f) * 100f).toInt()
}

enum class DownloadQueueStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Immutable
data class DownloadQueueItem(
    val track: Track,
    val status: DownloadQueueStatus,
    val fraction: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val errorMessage: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val percent: Int
        get() = (fraction.coerceIn(0f, 1f) * 100f).toInt()
}
