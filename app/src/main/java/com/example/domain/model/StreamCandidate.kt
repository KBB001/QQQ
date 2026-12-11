package com.example.domain.model

data class StreamCandidate(
    val url: String,
    val mimeType: String = "",
    val bitrateBps: Long = 0L,
    val source: String = "unknown"
)
