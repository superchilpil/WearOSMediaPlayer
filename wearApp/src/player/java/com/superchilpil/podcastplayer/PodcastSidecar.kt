package com.superchilpil.podcastplayer

import org.json.JSONObject

/**
 * Podcast Manager sidecar schema. Version 1 is written by PodcastMetadataExporter.
 * Paths are relative to the sidecar JSON file, not the selected tree root.
 */
internal data class PodcastSidecar(
    val schemaVersion: Int,
    val videoId: String,
    val title: String,
    val channelName: String,
    val playlistTitle: String,
    val audioFile: String,
    val thumbnail: String,
    val thumbnailName: String,
) {
    companion object {
        fun parse(json: String, manifestName: String): PodcastSidecar? = runCatching {
            val root = JSONObject(json)
            val playlist = root.optJSONObject("playlist")
            PodcastSidecar(
                schemaVersion = root.optInt("schemaVersion", 1),
                videoId = root.text("videoId").ifBlank {
                    manifestName.substringBeforeLast('.')
                },
                title = root.text("title"),
                channelName = root.text("channelName"),
                playlistTitle = playlist?.text("title").orEmpty()
                    .ifBlank { root.text("playlistTitle") }
                    .ifBlank { root.text("playlist") },
                audioFile = root.text("audioFile"),
                thumbnail = root.text("thumbnail"),
                thumbnailName = root.text("thumbnail").substringAfterLast('/').substringAfterLast('\\\\'),
            )
        }.getOrNull()
    }
}

private fun JSONObject.text(key: String): String {
    val value = opt(key) ?: return ""
    return when (value) {
        is String -> value.takeUnless { it == "null" }.orEmpty()
        is Number, is Boolean -> value.toString()
        else -> ""
    }
}
