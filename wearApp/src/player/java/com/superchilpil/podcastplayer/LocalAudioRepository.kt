package com.superchilpil.podcastplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.security.MessageDigest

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
    private data class AudioFile(val uri: Uri, val path: String, val name: String)

    fun scan(sidecarFolderUri: Uri? = null): List<PodcastEpisode> {
        val media = scanMediaStore()
        if (sidecarFolderUri == null) return media
        val tree = runCatching { DocumentFile.fromTreeUri(context, sidecarFolderUri) }.getOrNull()
            ?: return media
        val root = findLibraryRoot(tree) ?: tree
        val safAudio = collectAudio(root)
        val merged = (media + safAudio.mapNotNull { file ->
            val key = file.uri.toString()
            if (media.any { it.uri == key || it.path.endsWith(file.path, ignoreCase = true) }) null else PodcastEpisode(
                id = stableId(key),
                title = file.name.substringBeforeLast('.'),
                artist = "",
                album = "",
                durationMs = 0L,
                uri = key,
                artworkUri = null,
                playlist = file.path.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { "Unsorted" },
                path = file.path,
            )
        }).distinctBy { it.uri }
        return applySidecars(merged, root, safAudio)
            .sortedByDescending { it.id }
    }

    private fun scanMediaStore(): List<PodcastEpisode> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val result = mutableListOf<PodcastEpisode>()
        context.contentResolver.query(
            collection, projection, null, null,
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
                val folder = cursor.getString(relativePath).orEmpty().trimEnd('/')
                val display = cursor.getString(displayName).orEmpty()
                val albumKey = cursor.getLong(albumId)
                val artwork = if (albumKey > 0L) ContentUris.withAppendedId(
                    MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumKey,
                ).toString() else null
                result += PodcastEpisode(
                    id = mediaId,
                    title = cursor.getString(title)?.takeIf(String::isNotBlank) ?: display.substringBeforeLast('.'),
                    artist = cursor.getString(artist)?.takeUnless { it == "<unknown>" }.orEmpty(),
                    album = cursor.getString(album).orEmpty(),
                    durationMs = cursor.getLong(duration),
                    uri = ContentUris.withAppendedId(collection, mediaId).toString(),
                    artworkUri = artwork,
                    playlist = folder.substringAfterLast('/').ifBlank { "Unsorted" },
                    path = listOf(folder, display).filter(String::isNotBlank).joinToString("/"),
                )
            }
        }
        return result
    }

    private fun findLibraryRoot(selected: DocumentFile): DocumentFile? {
        if (selected.findFile(".wearosmediaplayer") != null) return selected
        return selected.listFiles().firstOrNull { it.isDirectory && it.findFile(".wearosmediaplayer") != null }
    }

    private fun collectAudio(root: DocumentFile): List<AudioFile> {
        val found = mutableListOf<AudioFile>()
        fun walk(folder: DocumentFile, prefix: String) {
            val children = runCatching { folder.listFiles().toList() }.getOrDefault(emptyList())
            children.forEach { child ->
                val name = child.name.orEmpty()
                val path = listOf(prefix, name).filter(String::isNotBlank).joinToString("/")
                if (child.isDirectory) walk(child, path)
                else if (child.isFile && AUDIO_EXTENSIONS.any { name.endsWith(it, true) }) {
                    found += AudioFile(child.uri, path, name)
                }
            }
        }
        walk(root, "")
        return found
    }

    private fun applySidecars(
        episodes: List<PodcastEpisode>,
        root: DocumentFile,
        audioFiles: List<AudioFile>,
    ): List<PodcastEpisode> {
        val sidecarRoot = root.findFile(".wearosmediaplayer") ?: return episodes
        val metadataFolder = sidecarRoot.findFile("episodes") ?: return episodes
        val thumbnails = sidecarRoot.findFile("thumbnails")
        val metadataFiles = runCatching { metadataFolder.listFiles().toList() }.getOrDefault(emptyList())
        val byUri = episodes.associateBy { it.uri }.toMutableMap()
        metadataFiles.filter { it.isFile && it.name?.endsWith(".json", true) == true }.forEach { document ->
            val raw = runCatching {
                context.contentResolver.openInputStream(document.uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: return@forEach
            val sidecar = PodcastSidecar.parse(raw, document.name.orEmpty()) ?: return@forEach

            // audioFile is relative to .wearosmediaplayer/episodes/<manifest>.json.
            // Resolve its full relative path (including nested playlist directories).
            val resolved = normalizeRelative("episodes/" + sidecar.audioFile)
                .removePrefix("../").let { normalizeRelative(it) }
            val candidate = audioFiles.firstOrNull { file ->
                normalizeRelative(file.path).equals(resolved, true)
            } ?: audioFiles.firstOrNull { file ->
                sidecar.videoId.isNotBlank() && file.name.contains(sidecar.videoId, true)
            } ?: audioFiles.firstOrNull { file ->
                file.name.equals(sidecar.audioFile.substringAfterLast('/').substringAfterLast('\\'), true)
            }
            val existing = candidate?.let { file ->
                byUri[file.uri.toString()] ?: episodes.firstOrNull { it.path.endsWith(file.path, true) }
            } ?: episodes.firstOrNull { it.path.endsWith(sidecar.audioFile.substringAfterLast('/'), true) }
                ?: return@forEach

            val thumbRelative = normalizeRelative("episodes/" + sidecar.thumbnail)
            val thumbName = thumbRelative.substringAfterLast('/')
            val thumbnail = thumbnails?.findFile(thumbName)?.takeIf { it.isFile }
            byUri[existing.uri] = existing.copy(
                title = sidecar.title.ifBlank { existing.title },
                artist = sidecar.channelName.ifBlank { existing.artist },
                playlist = sidecar.playlistTitle.ifBlank { existing.playlist },
                artworkUri = thumbnail?.uri?.toString() ?: existing.artworkUri,
            )
        }
        return episodes.map { byUri[it.uri] ?: it }
    }

    private fun normalizeRelative(value: String): String {
        val stack = ArrayDeque<String>()
        value.replace('\\', '/').split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        return stack.joinToString("/")
    }

    private fun stableId(value: String): Long {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return bytes.take(8).fold(0L) { acc, byte -> (acc shl 8) or (byte.toLong() and 0xff) }.and(Long.MAX_VALUE)
    }

    private companion object {
        val AUDIO_EXTENSIONS = listOf(".mp3", ".m4a", ".aac", ".ogg", ".opus", ".flac", ".wav", ".3gp")
    }
}
