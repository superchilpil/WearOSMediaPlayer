package com.jtg.wearosmediaplayer.library

import android.net.Uri

data class AudioItem(
    val uri: Uri,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val albumId: Long,
    val relativePath: String?,
    val artworkUri: Uri? = null
)
