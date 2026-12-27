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
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import coil3.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlin.math.abs

private val PodcastDarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF071A33),
    primaryContainer = Color(0xFF18365F),
    onPrimaryContainer = Color(0xFFD7E5FF),
    secondary = Color(0xFFB7C8E5),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF4F6FA),
    surface = Color(0xFF10151D),
    onSurface = Color(0xFFF4F6FA),
    surfaceVariant = Color(0xFF202936),
    onSurfaceVariant = Color(0xFFD0D8E5),
    surfaceContainer = Color(0xFF151C27),
    surfaceContainerHigh = Color(0xFF1D2735),
    outline = Color(0xFF718096),
)

private enum class PlayerScreen(val title: String) {
    HOME("WearOS Media Player"),
    LIBRARY("Library"),
    NOW_PLAYING("Now playing"),
    QUEUE("Queue"),
    PLAYLISTS("Playlists"),
    STORAGE("Watch storage"),
}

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
    val playlistStore = remember(context) { PlaylistStore(context) }
    var episodes by remember { mutableStateOf(emptyList<PodcastEpisode>()) }
    var playlists by remember { mutableStateOf(emptyMap<String, Set<Long>>()) }
    var screen by remember { mutableStateOf(PlayerScreen.HOME) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }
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
            queueTitles = (0 until player.mediaItemCount).mapNotNull {
                player.getMediaItemAt(it).mediaMetadata.title?.toString()
            }
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = update()
            override fun onIsPlayingChanged(playing: Boolean) = update()
        }
        player.addListener(listener)
        update()
        try {
            while (true) { delay(500); update() }
        } finally {
            player.removeListener(listener)
        }
    }

    episodeToAdd?.let { episode ->
        AlertDialog(
            onDismissRequest = { episodeToAdd = null },
            title = { Text("Add to playlist") },
            text = {
                Column {
                    if (playlists.isEmpty()) Text("Create a playlist first.")
                    else playlists.keys.forEach { name ->
                        TextButton(onClick = {
                            playlistStore.add(name, episode.id)
                            playlists = playlistStore.all()
                            episodeToAdd = null
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { episodeToAdd = null }) { Text("Close") } },
        )
    }

    val listState = rememberScalingLazyListState()
    AppScaffold {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentPadding = PaddingValues(
                    start = 8.dp, end = 8.dp,
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    bottom = 24.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (screen != PlayerScreen.HOME) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            IconButton(onClick = {
                                screen = PlayerScreen.HOME
                                selectedFolder = null
                                selectedPlaylist = null
                            }) {
                                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                            }
                            Text(
                                screen.title.uppercase(),
                                modifier = Modifier.weight(1f).padding(end = 36.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }

                when (screen) {
                    PlayerScreen.HOME -> {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("WEAROS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                Text("MEDIA PLAYER", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(4.dp))
                                Artwork(currentArtwork, Modifier.size(76.dp))
                                Text(currentTitle, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                Text(if (isPlaying) "PLAYING" else "PAUSED", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                        item { HomeAction("Library", "${episodes.size} audio files", Icons.Rounded.LibraryMusic) { screen = PlayerScreen.LIBRARY } }
                        item { HomeAction("Now playing", currentArtist.ifBlank { "Playback controls" }, Icons.Rounded.PlayArrow) { screen = PlayerScreen.NOW_PLAYING } }
                        item { HomeAction("Queue", "${queueTitles.size} queued tracks", Icons.Rounded.QueueMusic) { screen = PlayerScreen.QUEUE } }
                        item { HomeAction("Playlists", "${playlists.size} playlists", Icons.Rounded.PlaylistAdd) { screen = PlayerScreen.PLAYLISTS } }
                        item { HomeAction("Watch storage", "Space and library details", Icons.Rounded.Storage) { screen = PlayerScreen.STORAGE } }
                    }

                    PlayerScreen.LIBRARY -> {
                        if (!hasAudioPermission) {
                            item { Text("Allow audio access to scan music stored on this watch.", textAlign = TextAlign.Center) }
                            item { WearActionButton("Grant audio access", requestPermission) }
                        } else {
                            val folders = episodes.map {
                                it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" }
                            }.distinct().sorted()
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (selectedFolder == null) "${episodes.size} AUDIO FILES"
                                        else selectedFolder!!.substringAfterLast('/').uppercase(),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    IconButton(onClick = { refresh++ }) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh library")
                                    }
                                }
                            }
                            item {
                                WearActionButton(
                                    if (sidecarFolderUri == null) "Choose Podcast Manager folder" else "Change library folder",
                                    chooseSidecarFolder,
                                )
                            }
                            if (episodes.isEmpty()) {
                                item { Text("No audio found. Choose the folder mirrored by Podcast Manager.", textAlign = TextAlign.Center) }
                            } else if (selectedFolder == null) {
                                items(folders) { folder ->
                                    val count = episodes.count {
                                        it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" } == folder
                                    }
                                    LibraryRow(folder.substringAfterLast('/'), "$count tracks", Icons.Rounded.LibraryMusic) {
                                        selectedFolder = folder
                                    }
                                }
                            } else {
                                item { WearActionButton("All folders", { selectedFolder = null }, secondary = true) }
                                val visible = episodes.filter {
                                    it.path.substringBeforeLast('/', "").ifBlank { "Unsorted" } == selectedFolder
                                }
                                items(visible) { episode ->
                                    EpisodeRow(
                                        episode = episode,
                                        onPlay = {
                                            val player = controller ?: return@EpisodeRow
                                            player.setMediaItems(visible.map { it.toMediaItem() }, visible.indexOf(episode), 0L)
                                            player.prepare()
                                            player.play()
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            screen = PlayerScreen.NOW_PLAYING
                                        },
                                        onAdd = { episodeToAdd = episode },
                                        onDelete = { deleteEpisode(episode) },
                                    )
                                }
                            }
                        }
                    }

                    PlayerScreen.NOW_PLAYING -> {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Artwork(currentArtwork, Modifier.size(132.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(currentTitle, style = MaterialTheme.typography.titleSmall,
                                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(currentArtist, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(5.dp))
                                Text("${formatTime(position)} / ${formatTime(duration)}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = {
                                    controller?.seekToPreviousMediaItem()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }) { Icon(Icons.Rounded.SkipPrevious, "Previous") }
                                Surface(
                                    modifier = Modifier.size(58.dp).clip(CircleShape).clickable {
                                        if (controller?.isPlaying == true) controller.pause() else controller?.play()
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                            modifier = Modifier.size(32.dp),
                                        )
                                    }
                                }
                                IconButton(onClick = {
                                    controller?.seekToNextMediaItem()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }) { Icon(Icons.Rounded.SkipNext, "Next") }
                            }
                        }
                        item {
                            Text(
                                "Swipe left or right on the artwork to change tracks.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                                    .pointerInput(controller) {
                                        var drag = 0f
                                        detectHorizontalDragGestures(
                                            onHorizontalDrag = { _, amount -> drag += amount },
                                            onDragEnd = {
                                                if (abs(drag) > 45f) {
                                                    if (drag < 0) controller?.seekToNextMediaItem()
                                                    else controller?.seekToPreviousMediaItem()
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                                drag = 0f
                                            },
                                        )
                                    },
                            )
                        }
                    }

                    PlayerScreen.QUEUE -> {
                        item { Text("${queueTitles.size} TRACKS IN QUEUE", style = MaterialTheme.typography.labelSmall) }
                        if (queueTitles.isEmpty()) item { Text("Your queue is empty.", textAlign = TextAlign.Center) }
                        items(queueTitles) { title ->
                            LibraryRow(title, "Tap to play", Icons.Rounded.QueueMusic) {
                                val index = queueTitles.indexOf(title)
                                if (index >= 0) controller?.seekTo(index, 0L)
                                controller?.play()
                                screen = PlayerScreen.NOW_PLAYING
                            }
                        }
                    }

                    PlayerScreen.PLAYLISTS -> {
                        item {
                            OutlinedTextField(
                                value = newPlaylistName,
                                onValueChange = { newPlaylistName = it.take(40) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("New playlist") },
                            )
                        }
                        item {
                            WearActionButton("Create playlist", {
                                if (playlistStore.create(newPlaylistName)) {
                                    playlists = playlistStore.all()
                                    newPlaylistName = ""
                                }
                            }, enabled = newPlaylistName.isNotBlank())
                        }
                        val active = selectedPlaylist
                        if (active == null) {
                            if (playlists.isEmpty()) item { Text("Create a playlist, then add episodes from Library.", textAlign = TextAlign.Center) }
                            items(playlists.keys.toList()) { name ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).clickable { selectedPlaylist = name },
                                        ) {
                                            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis)
                                            Text("${playlists[name]?.size ?: 0} episodes",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary)
                                        }
                                        IconButton(onClick = {
                                            playlistStore.delete(name)
                                            playlists = playlistStore.all()
                                        }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete playlist") }
                                    }
                                }
                            }
                        } else {
                            item { WearActionButton("Back to playlists", { selectedPlaylist = null }, secondary = true) }
                            item { Text(active, style = MaterialTheme.typography.titleSmall) }
                            val members = episodes.filter { it.id in playlists[active].orEmpty() }
                            if (members.isEmpty()) item { Text("No episodes yet. Add them from Library.", textAlign = TextAlign.Center) }
                            items(members) { episode ->
                                EpisodeRow(
                                    episode = episode,
                                    onPlay = {
                                        controller?.setMediaItems(members.map { it.toMediaItem() }, members.indexOf(episode), 0L)
                                        controller?.prepare()
                                        controller?.play()
                                        screen = PlayerScreen.NOW_PLAYING
                                    },
                                    onAdd = null,
                                    onDelete = {
                                        playlistStore.remove(active, episode.id)
                                        playlists = playlistStore.all()
                                    },
                                    deleteLabel = "Remove",
                                )
                            }
                        }
                    }

                    PlayerScreen.STORAGE -> {
                        val storage = remember(refresh, libraryRefresh) { StatFs(Environment.getDataDirectory().absolutePath) }
                        item {
                            StorageStat("Free space", android.text.format.Formatter.formatFileSize(context, storage.availableBytes))
                        }
                        item {
                            StorageStat("Total space", android.text.format.Formatter.formatFileSize(context, storage.totalBytes))
                        }
                        item { StorageStat("Indexed audio", "${episodes.size} files") }
                        item {
                            Text(
                                "Files are stored locally on this watch. Select an episode's delete action in Library to remove it.",
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun HomeAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun LibraryRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun WearActionButton(label: String, onClick: () -> Unit, secondary: Boolean = false, enabled: Boolean = true) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(28.dp),
        color = if (secondary) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
        contentColor = if (secondary) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@androidx.compose.runtime.Composable
private fun EpisodeRow(
    episode: PodcastEpisode,
    onPlay: () -> Unit,
    onAdd: (() -> Unit)?,
    onDelete: () -> Unit,
    deleteLabel: String = "Delete",
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onPlay),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(episode.artworkUri, Modifier.size(42.dp))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(episode.title, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(episode.artist.ifBlank { episode.path.substringAfterLast('/') },
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onAdd != null) {
                    TextButton(onClick = onAdd) {
                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Add")
                    }
                }
                TextButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(deleteLabel)
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun StorageStat(label: String, value: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@androidx.compose.runtime.Composable
private fun Artwork(uri: String?, modifier: Modifier = Modifier) {
    if (uri != null) {
        AsyncImage(
            model = Uri.parse(uri),
            contentDescription = "Episode artwork",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        Surface(modifier = modifier.clip(RoundedCornerShape(16.dp)), color = MaterialTheme.colorScheme.surfaceVariant) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(28.dp))
            }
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
