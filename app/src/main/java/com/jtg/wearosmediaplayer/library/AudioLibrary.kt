package com.jtg.wearosmediaplayer.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.os.Environment
import java.io.File
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.util.Locale

/** Reads indexed media and a selected podcast folder without trusting optional provider columns. */
class AudioLibrary {
    fun scan(context: Context, treeUri: Uri? = null): List<AudioItem> {
        val found = linkedMapOf<String, AudioItem>()
        // Prefer the Podcast Manager directory so the library is a real folder tree,
        // not a flat mixture of every audio file indexed on the watch.
        scanDefaultPodcastDirectory(found)
        if (found.isEmpty()) scanMediaStore(context, found)
        if (treeUri != null) {
            try {
                scanTree(context, treeUri).forEach { found[it.uri.toString()] = it }
            } catch (_: Exception) {
                // A provider failure should not crash the app or discard MediaStore results.
            }
        }
        return found.values.sortedBy { it.title.lowercase(Locale.getDefault()) }
    }

    /**
     * Podcast Manager mirrors its configured watch directory under Music/Podcasts by default.
     * Direct file access is intentional here: some Wear OS builds ship without a document picker,
     * and Android permits direct access to shared audio files when READ_MEDIA_AUDIO is granted.
     */
    private fun scanDefaultPodcastDirectory(found: MutableMap<String, AudioItem>) {
        val root = File(Environment.getExternalStorageDirectory(), "Music/Podcasts")
        if (!root.isDirectory || !root.canRead()) return

        val metadataDirectory = File(root, ".wearosmediaplayer/episodes")
        val manifests = linkedMapOf<String, JSONObject>()
        if (metadataDirectory.isDirectory) {
            metadataDirectory.listFiles()?.filter { it.isFile && it.extension.equals("json", true) }
                ?.forEach { manifest ->
                    try {
                        val obj = JSONObject(manifest.readText())
                        val audioPath = obj.optString("audioFile")
                        if (audioPath.isNotBlank() && audioPath != "null") {
                            val audioCandidates = listOf(
                                File(metadataDirectory, audioPath),
                                File(root, audioPath)
                            )
                            val audio = audioCandidates.firstOrNull { it.isFile }?.canonicalFile
                            if (audio != null) manifests[audio.path.lowercase(Locale.ROOT)] = obj
                        }
                    } catch (_: Exception) { /* Ignore an invalid manifest and keep scanning. */ }
                }
        }

        val manifestsByFilename = manifests.values
            .groupBy { File(it.optString("audioFile")).name.lowercase(Locale.ROOT) }
            .filterValues { it.size == 1 }
            .mapValues { it.value.single() }

        val visited = hashSetOf<String>()
        fun visit(directory: File, depth: Int) {
            if (depth > 24 || found.size >= 5000 || !visited.add(directory.canonicalPath)) return
            val children = directory.listFiles() ?: return
            for (file in children) {
                if (found.size >= 5000) break
                try {
                    if (file.isDirectory) {
                        if (!file.name.equals(".wearosmediaplayer", true)) visit(file, depth + 1)
                    } else if (file.extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS && file.canRead()) {
                        val info = manifests[file.canonicalPath.lowercase(Locale.ROOT)]
                            ?: manifestsByFilename[file.name.lowercase(Locale.ROOT)]
                        val thumbnailPath = info?.optString("thumbnail")
                        val thumbnail = if (!thumbnailPath.isNullOrBlank() && thumbnailPath != "null") {
                            try {
                                val candidates = listOf(
                                    File(metadataDirectory, thumbnailPath),
                                    File(root, thumbnailPath),
                                    File(root, ".wearosmediaplayer/thumbnails/${info.optString("videoId")}.jpg")
                                )
                                candidates.firstOrNull { it.isFile }?.canonicalFile?.let(Uri::fromFile)
                            } catch (_: Exception) { null }
                        } else null
                        val uri = Uri.fromFile(file)
                        found[uri.toString()] = AudioItem(
                            uri,
                            info?.optString("title")?.takeIf { it.isNotBlank() && it != "null" }
                                ?: file.nameWithoutExtension,
                            info?.optString("channelName")?.takeIf { it.isNotBlank() && it != "null" },
                            info?.optJSONObject("playlist")?.optString("title")?.takeIf { it.isNotBlank() && it != "null" },
                            0L, 0L, file.relativeTo(root).invariantSeparatorsPath, thumbnail
                        )
                    }
                } catch (_: Exception) { /* Skip unreadable entries. */ }
            }
        }
        visit(root, 0)
    }

    private fun scanMediaStore(context: Context, found: MutableMap<String, AudioItem>) {
        // Wear OS media providers differ: try both aggregate and legacy external collections.
        val collections = listOf(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        ).distinct()
        val projections = listOf(
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.RELATIVE_PATH),
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID),
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE)
        )
        for (collection in collections) {
            for (projection in projections) {
                val before = found.size
                try {
                    context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
                        val id = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                        val title = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                        if (id >= 0 && title >= 0) {
                            val artist = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                            val album = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                            val duration = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                            val albumId = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                            val path = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                            while (cursor.moveToNext()) {
                                val rowId = cursor.getLong(id)
                                val uri = ContentUris.withAppendedId(collection, rowId)
                                val albumValue = if (albumId >= 0) cursor.getLong(albumId) else 0L
                                val artwork = if (albumValue > 0L) ContentUris.withAppendedId(
                                    Uri.parse("content://media/external/audio/albumart"), albumValue
                                ) else null
                                found[uri.toString()] = AudioItem(
                                    uri,
                                    cursor.getString(title)?.takeIf { it.isNotBlank() } ?: "Unknown title",
                                    artist.takeIf { it >= 0 }?.let { cursor.getString(it) },
                                    album.takeIf { it >= 0 }?.let { cursor.getString(it) },
                                    duration.takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L,
                                    albumValue,
                                    path.takeIf { it >= 0 }?.let { cursor.getString(it) },
                                    artwork
                                )
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Continue to the next provider query; Wear OS media providers vary.
                }
                if (found.size > before) break
            }
            if (found.isNotEmpty()) return
        }
    }

    private fun scanTree(context: Context, treeUri: Uri): List<AudioItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val metadataEntries = readEpisodeMetadata(context, root)
        val metadata = metadataEntries.mapKeys { normalize(it.key) }
        val metadataByFilename = metadataEntries.entries.groupBy { normalize(it.key).substringAfterLast('/') }
            .filterValues { it.size == 1 }.mapValues { it.value.single().value }
        val result = mutableListOf<AudioItem>()
        val visited = hashSetOf<String>()
        fun visit(dir: DocumentFile, relative: String, depth: Int) {
            if (depth > 24 || result.size >= 5000 || !visited.add(dir.uri.toString())) return
            val children = try { dir.listFiles() } catch (_: Exception) { return }
            for (file in children) {
                if (result.size >= 5000) break
                val name = try { file.name } catch (_: Exception) { null } ?: continue
                val path = if (relative.isEmpty()) name else relative + "/" + name
                try {
                    if (file.isDirectory) {
                        if (!name.equals(".wearosmediaplayer", true)) visit(file, path, depth + 1)
                    } else if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in AUDIO_EXTENSIONS) {
                        val key = normalize(path)
                        val info = metadata[key] ?: metadata.entries.firstOrNull { entry ->
                            key.endsWith("/" + entry.key) || entry.key.endsWith("/" + key)
                        }?.value ?: metadataByFilename[key.substringAfterLast('/')]
                        result += AudioItem(
                            file.uri,
                            info?.optString("title")?.takeIf { it.isNotBlank() && it != "null" }
                                ?: name.substringBeforeLast('.', name),
                            info?.optString("channelName")?.takeIf { it.isNotBlank() && it != "null" },
                            info?.optJSONObject("playlist")?.optString("title")?.takeIf { it.isNotBlank() && it != "null" }
                                ?: info?.optString("playlistTitle")?.takeIf { it.isNotBlank() && it != "null" },
                            0L, 0L, path, resolveThumbnail(root, info?.optString("thumbnail"))
                        )
                    }
                } catch (_: Exception) { /* Skip inaccessible entries. */ }
            }
        }
        visit(root, "", 0)
        return result
    }

    private fun readEpisodeMetadata(context: Context, root: DocumentFile): Map<String, JSONObject> {
        val folder = try { root.findFile(".wearosmediaplayer")?.findFile("episodes") }
            catch (_: Exception) { null } ?: return emptyMap()
        val files = try { folder.listFiles() } catch (_: Exception) { return emptyMap() }
        return buildMap {
            files.filter { it.isFile && it.name?.endsWith(".json", true) == true }.forEach { file ->
                try {
                    val text = context.contentResolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() }
                        ?: return@forEach
                    val obj = JSONObject(text)
                    val audio = obj.optString("audioFile")
                    if (audio.isNotBlank()) put(audio, obj)
                } catch (_: Exception) { /* Ignore malformed metadata. */ }
            }
        }
    }


    private fun resolveThumbnail(root: DocumentFile, relativePath: String?): Uri? {
        if (relativePath.isNullOrBlank() || relativePath == "null") return null
        return try {
            // Podcast Manager stores thumbnail paths relative to .wearosmediaplayer/episodes.
            val normalized = relativePath.replace('\\', '/').trimStart('/')
            val parts = normalized.split('/').filter { it.isNotBlank() && it != "." }
            var current = if (parts.firstOrNull() == "..") {
                root.findFile(".wearosmediaplayer")?.findFile("thumbnails") ?: return null
            } else root
            val remaining = if (parts.firstOrNull() == ".." && parts.getOrNull(1) == "thumbnails") parts.drop(2)
                else if (parts.firstOrNull() == "..") parts.drop(1) else parts
            remaining.forEach { part -> current = current.findFile(part) ?: return null }
            current.uri.takeIf { current.isFile }
        } catch (_: Exception) {
            null
        }
    }

    private fun normalize(path: String) = path.replace('\\', '/').trim('/').lowercase(Locale.ROOT)

    companion object {
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma")
    }
}
