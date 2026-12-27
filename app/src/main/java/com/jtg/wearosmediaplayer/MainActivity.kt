package com.jtg.wearosmediaplayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.TimeText
import com.google.common.util.concurrent.ListenableFuture
import coil.compose.AsyncImage
import com.jtg.wearosmediaplayer.library.AudioItem
import com.jtg.wearosmediaplayer.library.AudioLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF080B12)
private val Panel = Color(0xFF171D2A)
private val Accent = Color(0xFFB7F36B)
private val Muted = Color(0xFF9AA6B8)

class MainActivity : ComponentActivity() {
    private val permissionState = mutableStateOf(false)
    private val folderUriState = mutableStateOf<String?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controllerState = mutableStateOf<MediaController?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissionState.value = hasAudioPermission() }

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, IntentFlags.READ)
                getSharedPreferences("library", MODE_PRIVATE).edit()
                    .putString("podcast_tree_uri", uri.toString()).apply()
                folderUriState.value = uri.toString()
            } catch (error: Exception) {
                // Keep this session usable, but report that long-term access was not granted.
                folderUriState.value = uri.toString()
                Toast.makeText(
                    this,
                    "Folder access could not be saved: " + (error.message ?: "permission error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionState.value = hasAudioPermission()
        folderUriState.value = getSharedPreferences("library", MODE_PRIVATE)
            .getString("podcast_tree_uri", null)
        setContent {
            MaterialTheme {
                PlayerApp(
                    controllerState = controllerState,
                    permissionState = permissionState,
                    folderUri = folderUriState.value,
                    onRequestPermission = { requestAudioPermission() },
                    onChooseFolder = {
                        // Some Wear OS images ship without a document picker.
                        // The library scan reads the Podcast Manager sync directory directly.
                    }
                )
            }
        }
        if (!permissionState.value ||
            (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED)
        ) requestAudioPermission()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, com.jtg.wearosmediaplayer.playback.PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try { controllerState.value = future.get() }
            catch (_: Exception) { controllerState.value = null }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerState.value?.release()
        controllerState.value = null
        controllerFuture?.cancel(false)
        controllerFuture = null
        super.onStop()
    }

    private fun requestAudioPermission() {
        if (hasAudioPermission()) {
            permissionState.value = true
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES))
            }
            return
        }
        permissionLauncher.launch(
            if (Build.VERSION.SDK_INT >= 33) arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_IMAGES
            ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        )
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private object IntentFlags {
        const val READ = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
    }
}

@Composable
private fun PlayerApp(
    controllerState: MutableState<MediaController?>,
    permissionState: MutableState<Boolean>,
    folderUri: String?,
    onRequestPermission: () -> Unit,
    onChooseFolder: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val focusRequester = remember { FocusRequester() }
    var tracks by remember { mutableStateOf(emptyList<AudioItem>()) }
    var scanning by remember { mutableStateOf(false) }
    var volumeAccumulator by remember { mutableFloatStateOf(0f) }
    var selectedTab by remember { mutableStateOf("Library") }
    val controller = controllerState.value
    val scope = rememberCoroutineScope()
    var playbackRevision by remember(controller) { mutableIntStateOf(0) }
    LaunchedEffect(controller) {
        while (controller != null) {
            kotlinx.coroutines.delay(500)
            playbackRevision++
        }
    }
    val currentTitle = remember(playbackRevision, controller) {
        controller?.currentMediaItem?.mediaMetadata?.title?.toString()
    }
    val currentArtist = remember(playbackRevision, controller) {
        controller?.currentMediaItem?.mediaMetadata?.artist?.toString()
    }
    val isPlaying = remember(playbackRevision, controller) { controller?.isPlaying == true }

    DisposableEffect(controller) {
        if (controller == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { playbackRevision++ }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playbackRevision++ }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }

    fun refreshLibrary() {
        scanning = true
        scope.launch {
            tracks = withContext(Dispatchers.IO) {
                AudioLibrary().scan(context, folderUri?.let(Uri::parse))
            }
            scanning = false
        }
    }

    LaunchedEffect(permissionState.value, folderUri) {
        if (permissionState.value || folderUri != null) refreshLibrary()
    }

    fun playAt(index: Int) {
        val activeController = controllerState.value ?: return
        val queue = tracks.map { track ->
            MediaItem.Builder()
                .setMediaId(track.uri.toString())
                .setUri(track.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist ?: "Unknown artist")
                        .setAlbumTitle(track.album)
                        .setArtworkUri(track.artworkUri)
                        .build()
                ).build()
        }
        if (queue.isNotEmpty()) {
            activeController.setMediaItems(queue, index.coerceIn(queue.indices), C.TIME_UNSET)
            activeController.prepare()
            activeController.play()
            selectedTab = "Playing"
        }
    }

    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold {
            Column(
                Modifier.fillMaxSize()
                    .background(Ink)
                    .focusRequester(focusRequester)
                    .onPreRotaryScrollEvent { event ->
                        volumeAccumulator += event.verticalScrollPixels
                        var changed = false
                        while (volumeAccumulator >= 24f) {
                            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE)
                            volumeAccumulator -= 24f
                            changed = true
                        }
                        while (volumeAccumulator <= -24f) {
                            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE)
                            volumeAccumulator += 24f
                            changed = true
                        }
                        if (changed) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        true
                    }.focusable().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LaunchedEffect(Unit) { focusRequester.requestFocus() }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("AUDIO", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text("Your library", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(Modifier.background(Panel, CircleShape).padding(horizontal = 11.dp, vertical = 7.dp)) {
                        Text(if (scanning) "…" else "${tracks.size}", color = Accent,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TabPill("Library", selectedTab == "Library", Modifier.weight(1f)) { selectedTab = "Library" }
                    TabPill("Playing", selectedTab == "Playing", Modifier.weight(1f)) { selectedTab = "Playing" }
                }

                if (selectedTab == "Playing") {
                    Spacer(Modifier.height(8.dp))
                    Column(
                            Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(92.dp).clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF293447)),
                                contentAlignment = Alignment.Center
                            ) {
                                val artwork = controller?.currentMediaItem?.mediaMetadata?.artworkUri
                                if (artwork != null) {
                                    AsyncImage(
                                        model = artwork,
                                        contentDescription = "Album artwork",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text("♫", color = Accent, fontSize = 48.sp)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(currentTitle ?: "Nothing playing", color = Color.White,
                                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Text(currentArtist ?: "Choose something from your library", color = Muted,
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val duration = controller?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                            val position = controller?.currentPosition?.coerceIn(0L, duration) ?: 0L
                            val progress = if (duration > 0L) position.toFloat() / duration.toFloat() else 0f
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier.fillMaxWidth().height(4.dp)
                                    .background(Color(0xFF354052), CircleShape)
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                                        .background(Accent, CircleShape)
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTime(position), color = Muted, fontSize = 9.sp)
                                Text(if (duration > 0L) formatTime(duration) else "--:--", color = Muted, fontSize = 9.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { controller?.seekToPreviousMediaItem() }) { Text("Prev") }
                                Button(onClick = {
                                    if (isPlaying) controller?.pause()
                                    else if ((controller?.mediaItemCount ?: 0) > 0) controller?.play()
                                    else if (tracks.isNotEmpty()) playAt(0)
                                }) { Text(if (isPlaying) "Pause" else "Play") }
                                Button(onClick = { controller?.seekToNextMediaItem() }) { Text("Next") }
                            }
                            Spacer(Modifier.height(7.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = {
                                    controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
                                }) {
                                    Text(if (controller?.shuffleModeEnabled == true) "Shuffle on" else "Shuffle",
                                        color = if (controller?.shuffleModeEnabled == true) Accent else Muted, fontSize = 10.sp)
                                }
                                TextButton(onClick = {
                                    controller?.let {
                                        it.repeatMode = when (it.repeatMode) {
                                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                            else -> Player.REPEAT_MODE_OFF
                                        }
                                    }
                                }) {
                                    Text(when (controller?.repeatMode) {
                                        Player.REPEAT_MODE_ALL -> "Repeat all"
                                        Player.REPEAT_MODE_ONE -> "Repeat one"
                                        else -> "Repeat off"
                                    }, color = if (controller?.repeatMode != Player.REPEAT_MODE_OFF) Accent else Muted, fontSize = 10.sp)
                                }
                            }
                        }
                    Spacer(Modifier.height(8.dp))
                    Text("Turn the crown to adjust volume", color = Muted, fontSize = 10.sp)
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = { refreshLibrary() }, enabled = !scanning, modifier = Modifier.weight(1f)) {
                            Text(if (scanning) "Scanning" else "Refresh")
                        }
                        Button(onClick = { refreshLibrary() }, modifier = Modifier.weight(1f)) {
                            Text("Scan Podcasts")
                        }
                    }
                    if (tracks.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(if (scanning) "Looking for audio…" else "No audio found",
                            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Sync audio to Music/Podcasts with Podcast Manager, then scan again.",
                            color = Muted, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        if (!permissionState.value) {
                            TextButton(onClick = onRequestPermission) { Text("Allow media access") }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(bottom = 8.dp)
                        ) {
                            itemsIndexed(tracks, key = { _, item -> item.uri.toString() }) { index, track ->
                                Box(
                                    modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(15.dp))
                                ) {
                                    TextButton(
                                        onClick = { playAt(index) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                                    .background(Color(0xFF293447)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (track.artworkUri != null) {
                                                    AsyncImage(
                                                        model = track.artworkUri,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Text("♫", color = Accent, fontSize = 19.sp)
                                                }
                                            }
                                            Spacer(Modifier.width(9.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(track.title, color = Color.White, fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(track.artist ?: track.album ?: "Audio file", color = Muted,
                                                    fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", color = Accent, fontSize = 21.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Keep essential playback controls visible while browsing the library.
                    if ((controller?.mediaItemCount ?: 0) > 0) {
                        val miniArtwork = controller?.currentMediaItem?.mediaMetadata?.artworkUri
                        Row(
                            Modifier.fillMaxWidth()
                                .background(Panel, RoundedCornerShape(17.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF293447)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (miniArtwork != null) {
                                    AsyncImage(
                                        model = miniArtwork,
                                        contentDescription = "Current episode artwork",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text("♫", color = Accent, fontSize = 20.sp)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    currentTitle ?: "Now playing",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    currentArtist ?: "Audio",
                                    color = Muted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                if (isPlaying) controller?.pause() else controller?.play()
                            }) {
                                Text(if (isPlaying) "Ⅱ" else "▶", color = Accent, fontSize = 17.sp)
                            }
                            TextButton(onClick = { controller?.seekToNextMediaItem() }) {
                                Text("»", color = Color.White, fontSize = 19.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = modifier.background(if (selected) Accent else Panel, RoundedCornerShape(50))
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
            Text(label, color = if (selected) Ink else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}


private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
