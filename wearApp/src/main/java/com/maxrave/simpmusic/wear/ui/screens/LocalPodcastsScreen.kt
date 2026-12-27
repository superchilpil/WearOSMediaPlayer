package com.maxrave.simpmusic.wear.ui.screens

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.maxrave.domain.data.player.GenericMediaItem
import com.maxrave.domain.data.player.GenericMediaMetadata
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.simpmusic.wear.ui.components.WearEmptyState
import com.maxrave.simpmusic.wear.ui.components.WearList
import com.maxrave.simpmusic.wear.ui.components.WearScreenHeader

private const val PODCAST_FOLDER = "Music/Podcasts/"

private data class LocalPodcastAudio(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val uri: String,
)

@Composable
fun LocalPodcastsScreen(
    mediaPlayerHandler: MediaPlayerHandler,
    onBack: () -> Unit,
    openNowPlaying: () -> Unit,
) {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    var tracks by remember { mutableStateOf<List<LocalPodcastAudio>>(emptyList()) }
    var refreshKey by remember { mutableStateOf(0) }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (granted) refreshKey++
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(permission)
    }
    LaunchedEffect(hasPermission, refreshKey) {
        if (!hasPermission) return@LaunchedEffect
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= 29) {
            selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("${PODCAST_FOLDER}%")
        } else {
            selection = "${MediaStore.Audio.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("/storage/emulated/0/${PODCAST_FOLDER}%")
        }
        val found = mutableListOf<LocalPodcastAudio>()
        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() }
                    ?: cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME))?.substringBeforeLast(".")
                    ?: "Podcast episode"
                val artist = cursor.getString(artistColumn)?.takeUnless { it == "<unknown>" }.orEmpty()
                val uri = ContentUris.withAppendedId(collection, id).toString()
                found += LocalPodcastAudio(id, title, artist, cursor.getLong(durationColumn), uri)
            }
        }
        tracks = found
    }

    WearList(state = listState) {
        item {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Local podcasts", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { refreshKey++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            }
        }
        if (!hasPermission) {
            item {
                WearEmptyState(
                    title = "Audio permission required",
                    hint = "Allow audio access to scan Music/Podcasts on this watch.",
                )
            }
        } else if (tracks.isEmpty()) {
            item {
                WearEmptyState(
                    title = "No local podcasts found",
                    hint = "Copy MP3 episodes into Music/Podcasts on the watch, then refresh.",
                )
            }
        } else {
            item { Text("${tracks.size} episodes", style = MaterialTheme.typography.labelSmall) }
            items(tracks.size) { index ->
                val track = tracks[index]
                Column(
                    modifier = Modifier.fillMaxWidth().clickable {
                        mediaPlayerHandler.addMediaItem(
                            GenericMediaItem(
                                mediaId = "local-podcast:${track.id}",
                                uri = track.uri,
                                metadata = GenericMediaMetadata(
                                    title = track.title,
                                    artist = track.artist,
                                    description = "Local podcast",
                                ),
                            ),
                            playWhenReady = true,
                        )
                        openNowPlaying()
                    }.padding(vertical = 9.dp),
                ) {
                    Text(track.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (track.artist.isNotBlank()) {
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (track.durationMs > 0) {
                        val minutes = track.durationMs / 60000
                        val seconds = (track.durationMs / 1000) % 60
                        Text("${minutes}:${seconds.toString().padStart(2, '0')}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
