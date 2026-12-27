package com.superchilpil.podcastplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject

data class PodcastEpisode(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: String,
    val artworkUri: String?,
    val playlist: String,
    val path: String,
)

class LocalAudioRepository(private val context: Context) {
    fun scan(sidecarFolderUri: Uri? = null): List<PodcastEpisode> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val episodes = mutableListOf<PodcastEpisode>()
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("Music/Podcasts/%"),
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val relativePath = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val displayName = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(id)
                val folderPath = cursor.getString(relativePath).orEmpty()
                val playlist = folderPath.removePrefix("Music/Podcasts/").trimEnd('/').substringBefore('/')
                    .ifBlank { "Unsorted" }
                val albumKey = cursor.getLong(albumId)
                val artwork = if (albumKey > 0L) {
                    ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumKey).toString()
                } else null
                val display = cursor.getString(displayName).orEmpty()
                episodes += PodcastEpisode(
                    id = mediaId,
                    title = cursor.getString(title)?.takeIf(String::isNotBlank) ?: display.substringBeforeLast('.'),
                    artist = cursor.getString(artist)?.takeUnless { it == "<unknown>" }.orEmpty(),
                    album = cursor.getString(album).orEmpty(),
                    durationMs = cursor.getLong(duration),
                    uri = ContentUris.withAppendedId(collection, mediaId).toString(),
                    artworkUri = artwork,
                    playlist = playlist,
                    path = folderPath + display,
                )
            }
        }
        return sidecarFolderUri?.let { applySidecars(episodes, it) } ?: episodes
    }

    private fun applySidecars(episodes: List<PodcastEpisode>, treeUri: Uri): List<PodcastEpisode> {
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return episodes
        val sidecarRoot = root.findFile(".wearosmediaplayer") ?: return episodes
        val metadataFolder = sidecarRoot.findFile("episodes") ?: return episodes
        val thumbnailsFolder = sidecarRoot.findFile("thumbnails")
        val metadataFiles = runCatching { metadataFolder.listFiles().toList() }.getOrDefault(emptyList())

        val updates = mutableMapOf<Long, PodcastEpisode>()
        metadataFiles.filter { it.isFile && it.name?.endsWith(".json", true) == true }.forEach { document ->
            val metadata = runCatching {
                context.contentResolver.openInputStream(document.uri)?.bufferedReader()?.use { JSONObject(it.readText()) }
            }.getOrNull() ?: return@forEach
            val videoId = metadata.firstText("youtubeId", "videoId", "id")
                .ifBlank { document.name.orEmpty().substringBeforeLast('.') }
            val audioPath = metadata.firstText("audioFile", "audioPath", "filePath", "filename")
            val audioName = audioPath.substringAfterLast('/').substringAfterLast('\\')
            val episode = episodes.firstOrNull { candidate ->
                (videoId.isNotBlank() && candidate.path.contains("[$videoId]")) ||
                    (audioName.isNotBlank() && candidate.path.endsWith(audioName, ignoreCase = true))
            } ?: return@forEach

            val thumbnailPath = metadata.firstText("thumbnailPath", "thumbnail", "artworkPath", "imagePath")
            val thumbnailName = thumbnailPath.substringAfterLast('/').substringAfterLast('\\')
            val thumbnail = thumbnailsFolder?.let { folder ->
                sequenceOf(
                    thumbnailName.takeIf(String::isNotBlank),
                    "$videoId.jpg", "$videoId.jpeg", "$videoId.png", "$videoId.webp",
                ).filterNotNull().mapNotNull(folder::findFile).firstOrNull { it.isFile }
            }
            updates[episode.id] = episode.copy(
                title = metadata.firstText("title", "episodeTitle").ifBlank { episode.title },
                artist = metadata.firstText("channel", "podcast", "show").ifBlank { episode.artist },
                playlist = metadata.firstText("playlist", "playlistName").ifBlank { episode.playlist },
                artworkUri = thumbnail?.uri?.toString() ?: episode.artworkUri,
            )
        }
        return episodes.map { updates[it.id] ?: it }
    }

    private fun JSONObject.firstText(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> optString(key).takeIf { it.isNotBlank() && it != "null" } }.orEmpty()
}
