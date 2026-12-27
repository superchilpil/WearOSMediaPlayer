package com.superchilpil.podcastplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile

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
        val metadataFiles = runCatching { metadataFolder.listFiles().toList() }.getOrDefault(emptyList())

        val updates = mutableMapOf<Long, PodcastEpisode>()
        metadataFiles.filter { it.isFile && it.name?.endsWith(".json", true) == true }.forEach { document ->
            val manifestName = document.name.orEmpty()
            val raw = runCatching {
                context.contentResolver.openInputStream(document.uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: return@forEach
            val sidecar = PodcastSidecar.parse(raw, manifestName) ?: return@forEach

            // Podcast Manager stores audioFile and thumbnail as paths relative to
            // the JSON file. Resolve thumbnail paths within the selected package.
            val audioName = sidecar.audioFile.substringAfterLast('/').substringAfterLast('\\')
            val episode = episodes.firstOrNull { candidate ->
                (sidecar.videoId.isNotBlank() && candidate.path.contains("[$" + sidecar.videoId + "]")) ||
                    (audioName.isNotBlank() && candidate.path.endsWith(audioName, ignoreCase = true))
            } ?: return@forEach

            val thumbnailName = sidecar.thumbnail.substringAfterLast('/').substringAfterLast('\\')
            val thumbnailFolder = sidecarRoot.findFile("thumbnails")
            val thumbnail = thumbnailName.takeIf(String::isNotBlank)
                ?.let(thumbnailFolder?.let { folder -> { name -> folder.findFile(name) } })
                ?.takeIf { it.isFile }
            updates[episode.id] = episode.copy(
                title = sidecar.title.ifBlank { episode.title },
                artist = sidecar.channelName.ifBlank { episode.artist },
                playlist = sidecar.playlistTitle.ifBlank { episode.playlist },
                artworkUri = thumbnail?.uri?.toString() ?: episode.artworkUri,
            )
        }
        return episodes.map { updates[it.id] ?: it }
    }
}
