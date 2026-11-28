package com.hiresplayer.core.model

import android.net.Uri

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val filePath: String,
    val contentUri: Uri,
    val albumArtUri: Uri
)

data class AudioTechInfo(
    val codec: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val channels: Int,
    val outputMode: String,
    val dacName: String? = null
) {
    val shortBadge: String
        get() = "$codec • ${bitDepth}-bit / ${sampleRateHz / 1000.0} kHz"
}
