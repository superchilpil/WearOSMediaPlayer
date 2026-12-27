package com.superchilpil.podcastplayer

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import android.provider.MediaStore
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val PodcastDarkColors = darkColorScheme(
    primary = Color(0xFF78A9FF),
    onPrimary = Color(0xFF071A33),
    primaryContainer = Color(0xFF18365F),
    onPrimaryContainer = Color(0xFFD7E5FF),
    secondary = Color(0xFFB7C8E5),
    onSecondary = Color(0xFF1B2738),
    background = Color(0xFF05070B),
    onBackground = Color(0xFFF4F6FA),
    surface = Color(0xFF0D1118),
    onSurface = Color(0xFFF4F6FA),
    surfaceVariant = Color(0xFF202936),
    onSurfaceVariant = Color(0xFFD0D8E5),
    surfaceContainer = Color(0xFF151C27),
    surfaceContainerHigh = Color(0xFF1D2735),
    outline = Color(0xFF718096),
)

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var hasAudioPermission by mutableStateOf(false)
    private var sidecarFolderUri by mutableStateOf<String?>(null)
    private var libraryRefresh by mutableIntStateOf(0)

    private val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasAudioPermission = it
    }
    private val sidecarFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            getSharedPreferences("podcast_sidecars", MODE_PRIVATE).edit().putString("tree_uri", uri.toString()).apply()
            sidecarFolderUri = uri.toString()
            libraryRefresh++
        }
    }
    private val deleteRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) libraryRefresh++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasAudioPermission = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        sidecarFolderUri = getSharedPreferences("podcast_sidecars", MODE_PRIVATE).getString("tree_uri", null)
        setContent {
            MaterialTheme(colorScheme = PodcastDarkColors) {
                PodcastPlayerApp(
                    controller = controller,
                    hasAudioPermission = hasAudioPermission,
                    requestPermission = { permissionRequest.launch(permission) },
                    sidecarFolderUri = sidecarFolderUri,
                    chooseSidecarFolder = { sidecarFolderPicker.launch(null) },
                    libraryRefresh = libraryRefresh,
                    deleteEpisode = { episode ->
                        val pending = MediaStore.createDeleteRequest(contentResolver, listOf(Uri.parse(episode.uri)))
                        deleteRequest.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().also { future ->
            future.addListener({ runCatching { controller = future.get() } }, ContextCompat.getMainExecutor(this))
        }
    }

    override fun onDestroy() {
        controller = null
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun PodcastPlayerApp(
    controller: MediaController?,
    hasAudioPermission: Boolean,
    requestPermission: () -> Unit,
    sidecarFolderUri: String?,
    chooseSidecarFolder: () -> Unit,
    libraryRefresh: Int,
    deleteEpisode: (PodcastEpisode) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val repository = remember(context) { LocalAudioRepository(context) }
    var episodes by remember { mutableStateOf(emptyList<PodcastEpisode>()) }
    var tab by remember { mutableIntStateOf(0) }
    val playlistStore = remember(context) { PlaylistStore(context) }
    var playlists by remember { mutableStateOf(emptyMap<String, Set<Long>>()) }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }
    var episodeToAdd by remember { mutableStateOf<PodcastEpisode?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf("Nothing playing") }
    var currentArtist by remember { mutableStateOf("") }
    var currentArtwork by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var queueTitles by remember { mutableStateOf(emptyList<String>()) }

    LaunchedEffect(hasAudioPermission, refresh, sidecarFolderUri, libraryRefresh) {
        episodes = if (hasAudioPermission) repository.scan(sidecarFolderUri?.let(Uri::parse)) else emptyList()
        playlists = playlistStore.all()
    }
    LaunchedEffect(controller) {
        val player = controller ?: return@LaunchedEffect
        fun update() {
            isPlaying = player.isPlaying
            currentTitle = player.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Nothing playing"
            currentArtist = player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
            currentArtwork = player.currentMediaItem?.mediaMetadata?.artworkUri?.toString()
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            queueTitles = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaMetadata.title?.toString() }
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = update()
            override fun onIsPlayingChanged(playing: Boolean) = update()
        }
        player.addListener(listener)
        update()
        try {
            while (true) { delay(500); update() }
        } finally { player.removeListener(listener) }
    }

    episodeToAdd?.let { episode ->
        AlertDialog(
            onDismissRequest = { episodeToAdd = null },
            title = { Text("Add to playlist") },
            text = { Column { if (playlists.isEmpty()) Text("Create a playlist first.") else playlists.keys.forEach { name ->
                TextButton(onClick = { playlistStore.add(name, episode.id); playlists = playlistStore.all(); episodeToAdd = null }) { Text(name) }
            } } },
            confirmButton = { TextButton(onClick = { episodeToAdd = null }) { Text("Close") } },
        )
    }

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("WEAROS MEDIA PLAYER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TabButton("Library", tab == 0, Icons.Rounded.LibraryMusic) { tab = 0; selectedPlaylist = null; selectedFolder = null }
            TabButton("Queue", tab == 1, Icons.Rounded.QueueMusic) { tab = 1 }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TabButton("Playlists", tab == 2, Icons.Rounded.PlaylistAdd) { tab = 2 }
            TabButton("Storage", tab == 3, Icons.Rounded.Storage) { tab = 3 }
        }
        when (tab) {
            0 -> {
                if (!hasAudioPermission) {
                    Text("Allow audio access to scan Music/Podcasts on this watch.")
                    androidx.compose.material3.Button(onClick = requestPermission) { Text("Grant access") }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val folders = episodes.map { it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" } }.distinct().sorted()
                    val activeFolder = selectedFolder
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (activeFolder == null) "${episodes.size} audio files" else activeFolder.substringAfterLast('/'),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { refresh++ }) { Icon(Icons.Rounded.Refresh, "Refresh library") }
                    }
                    TextButton(onClick = chooseSidecarFolder) {
                        Text(if (sidecarFolderUri == null) "Select Podcast Manager library folder" else "Change library folder")
                    }
                    if (episodes.isEmpty()) {
                        Text("No audio files found. Select the folder mirrored by Podcast Manager, then refresh.")
                    } else if (activeFolder == null) {
                        folders.forEach { folder ->
                            Surface(Modifier.fillMaxWidth().clickable { selectedFolder = folder },
                                shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.LibraryMusic, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(folder.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${episodes.count { it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" } == folder }} tracks",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                            }
                        }
                    } else {
                        TextButton(onClick = { selectedFolder = null }) { Text("‹ All folders") }
                        val visibleEpisodes = episodes.filter {
                            it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" } == activeFolder
                        }
                        visibleEpisodes.forEach { episode ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(Modifier.weight(1f).clickable {
                                    val player = controller ?: return@clickable
                                    val items = visibleEpisodes.map { it.toMediaItem() }
                                    player.setMediaItems(items, visibleEpisodes.indexOf(episode), 0L)
                                    player.prepare()
                                    player.play()
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Artwork(episode.artworkUri, Modifier.size(40.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(episode.artist.ifBlank { episode.path.substringAfterLast('/') },
                                                maxLines = 1, color = MaterialTheme.colorScheme.secondary,
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                IconButton(onClick = { episodeToAdd = episode }) { Icon(Icons.Rounded.PlaylistAdd, "Add to playlist") }
                                IconButton(onClick = { deleteEpisode(episode) }) { Icon(Icons.Rounded.Delete, "Delete episode") }
                            }
                        }
                    }
                }
            }
            1 -> {
                Text("UP NEXT", style = MaterialTheme.typography.titleSmall)
                if (queueTitles.isEmpty()) Text("Your queue is empty.")
                queueTitles.forEachIndexed { index, title ->
                    Text("${index + 1}. $title", Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            2 -> {
                Text("PLAYLISTS", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it.take(48) },
                        modifier = Modifier.weight(1f), singleLine = true, label = { Text("New playlist") })
                    TextButton(onClick = {
                        if (playlistStore.create(newPlaylistName)) { playlists = playlistStore.all(); newPlaylistName = "" }
                    }, enabled = newPlaylistName.isNotBlank()) { Text("Create") }
                }
                val active = selectedPlaylist
                if (active == null) {
                    if (playlists.isEmpty()) Text("Create a playlist, then add episodes from Library.")
                    playlists.forEach { (name, ids) ->
                        Surface(Modifier.fillMaxWidth().clickable { selectedPlaylist = name }, shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(name); Text("${ids.size} episodes", style = MaterialTheme.typography.labelSmall) }
                                IconButton(onClick = { playlistStore.delete(name); playlists = playlistStore.all() }) { Icon(Icons.Rounded.Delete, "Delete playlist") }
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(active, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { selectedPlaylist = null }) { Text("Back") }
                    }
                    val members = episodes.filter { it.id in playlists[active].orEmpty() }
                    if (members.isEmpty()) Text("No episodes in this playlist. Add them from Library.")
                    members.forEach { episode ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(episode.title, Modifier.weight(1f).clickable {
                                val player = controller ?: return@clickable
                                player.setMediaItems(members.map { it.toMediaItem() }, members.indexOf(episode), 0L)
                                player.prepare(); player.play()
                            }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { playlistStore.remove(active, episode.id); playlists = playlistStore.all() }) {
                                Icon(Icons.Rounded.Delete, "Remove episode")
                            }
                        }
                    }
                }
            }
            else -> {
                Text("WATCH STORAGE", style = MaterialTheme.typography.titleSmall)
                val storage = remember(refresh, libraryRefresh) { StatFs(Environment.getDataDirectory().absolutePath) }
                Text("Free: ${android.text.format.Formatter.formatFileSize(context, storage.availableBytes)}")
                Text("Total: ${android.text.format.Formatter.formatFileSize(context, storage.totalBytes)}")
                Text("${episodes.size} audio files indexed from Music/Podcasts.")
                Text("Select the trash icon beside an episode to remove it. Android asks for confirmation before deleting the file.")
            }
        }

        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth().pointerInput(controller) {
                var drag = 0f
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, amount -> drag += amount },
                    onDragEnd = {
                        if (abs(drag) > 55f) {
                            if (drag < 0) controller?.seekToNextMediaItem() else controller?.seekToPreviousMediaItem()
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        drag = 0f
                    },
                )
            },
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(currentArtwork, Modifier.fillMaxWidth().height(116.dp))
                Spacer(Modifier.height(6.dp))
                Text(currentTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(currentArtist, maxLines = 1, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                Text("${formatTime(position)} / ${formatTime(duration)}", style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = { controller?.seekToPreviousMediaItem(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous")
                    }
                    IconButton(onClick = { if (controller?.isPlaying == true) controller.pause() else controller?.play(); haptics.performHapticFeedback(HapticFeedbackType.LongPress) }) {
                        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (isPlaying) "Pause" else "Play")
                    }
                    IconButton(onClick = { controller?.seekToNextMediaItem(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) {
                        Icon(Icons.Rounded.SkipNext, "Next")
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun TabButton(label: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(4.dp)) {
        Icon(icon, label, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@androidx.compose.runtime.Composable
private fun Artwork(uri: String?, modifier: Modifier = Modifier) {
    if (uri != null) AsyncImage(
        model = Uri.parse(uri),
        contentDescription = "Episode artwork",
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    ) else {
        Surface(modifier = modifier.clip(RoundedCornerShape(12.dp)), color = MaterialTheme.colorScheme.surfaceVariant) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.LibraryMusic, null) }
        }
    }
}

private fun PodcastEpisode.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(uri)
    .setUri(Uri.parse(uri))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri?.let(Uri::parse))
            .build(),
    )
    .build()

private fun formatTime(milliseconds: Long): String {
    val total = milliseconds / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
