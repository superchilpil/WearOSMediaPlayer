package com.jtg.wearosmediaplayer.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.util.Locale

/** Combines Android's indexed audio with the user-selected podcast folder. */
class AudioLibrary {
    fun scan(context: Context, treeUri: Uri? = null): List<AudioItem> {
        val found = linkedMapOf<String, AudioItem>()
        try {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.RELATIVE_PATH
            )
            context.contentResolver.query(
                collection, projection, null, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val path = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(id))
                    found[uri.toString()] = AudioItem(
                        uri, cursor.getString(title) ?: "Unknown title",
                        cursor.getString(artist), cursor.getString(album),
                        cursor.getLong(duration), cursor.getLong(albumId), cursor.getString(path)
                    )
                }
            }
        } catch (_: SecurityException) {
            // SAF access can still work when broad media permission is denied.
        } catch (_: IllegalArgumentException) {
            // Some Wear OS media providers omit optional MediaStore columns.
        }

        if (treeUri != null) {
            scanTree(context, treeUri).forEach { found.putIfAbsent(it.uri.toString(), it) }
        }
        return found.values.sortedBy { it.title.lowercase(Locale.getDefault()) }
    }

    private fun scanTree(context: Context, treeUri: Uri): List<AudioItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val metadata = readEpisodeMetadata(context, root)
        val result = mutableListOf<AudioItem>()

        fun visit(directory: DocumentFile, relative: String) {
            directory.listFiles().forEach { file ->
                val name = file.name ?: return@forEach
                val path = if (relative.isEmpty()) name else "$relative/$name"
                if (file.isDirectory) {
                    if (name != ".wearosmediaplayer") visit(file, path)
                } else if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in AUDIO_EXTENSIONS) {
                    val key = normalize(path)
                    val info = metadata.entries.firstOrNull { (manifestPath, _) ->
                        val normalized = normalize(manifestPath)
                        key == normalized || key.endsWith("/$normalized") ||
                            normalized.endsWith("/$key")
                    }?.value
                    val fallbackTitle = name.substringBeforeLast('.', name)
                    result += AudioItem(
                        uri = file.uri,
                        title = info?.optString("title")?.takeIf { !it.isNullOrBlank() && it != "null" } ?: fallbackTitle,
                        artist = info?.optString("channelName")?.takeIf { !it.isNullOrBlank() && it != "null" },
                        album = info?.optString("playlistTitle")?.takeIf { !it.isNullOrBlank() && it != "null" },
                        durationMs = 0L,
                        albumId = 0L,
                        relativePath = path
                    )
                }
            }
        }
        visit(root, "")
        return result
    }

    private fun readEpisodeMetadata(context: Context, root: DocumentFile): Map<String, JSONObject> {
        val episodes = root.findFile(".wearosmediaplayer")?.findFile("episodes") ?: return emptyMap()
        return buildMap {
            episodes.listFiles().filter { it.isFile && it.name?.endsWith(".json", true) == true }
                .forEach { manifest ->
                    try {
                        val json = context.contentResolver.openInputStream(manifest.uri)
                            ?.bufferedReader()?.use { it.readText() } ?: return@forEach
                        val obj = JSONObject(json)
                        val audio = obj.optString("audioFile")
                        if (audio.isNotBlank()) put(audio, obj)
                    } catch (_: Exception) { }
                }
        }
    }

    private fun normalize(path: String): String =
        path.replace('\\', '/').trim('/').lowercase(Locale.ROOT)

    companion object {
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma")
    }
}
