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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePriority
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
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
    val playPauseGesture = rememberOneHandedGestureConfiguration(
        action = OneHandedGestureAction.Primary,
        gestureId = "wearosmediaplayer_play_pause",
        priority = OneHandedGesturePriority.Clickable
    )
    val playPauseGestureIndicator = remember { OneHandedGestureClickIndicatorState() }
    val playPauseInteraction = remember { MutableInteractionSource() }
    var tracks by remember { mutableStateOf(emptyList<AudioItem>()) }
    var scanning by remember { mutableStateOf(false) }
    var volumeAccumulator by remember { mutableFloatStateOf(0f) }
    var folderScrollAccumulator by remember { mutableFloatStateOf(0f) }
    val folderListState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { 3 })
    val selectedTab = when (pagerState.currentPage) { 1 -> "Playing"; 2 -> "Settings"; else -> "Library" }
    var currentDirectory by remember { mutableStateOf("") }
    val controller = controllerState.value
    val scope = rememberCoroutineScope()
    var playbackRevision by remember(controller) { mutableIntStateOf(0) }

    LaunchedEffect(controller) {
        if (controller != null) while (true) {
            kotlinx.coroutines.delay(500)
            playbackRevision++
        }
    }
    val currentTitle = remember(playbackRevision, controller) { controller?.currentMediaItem?.mediaMetadata?.title?.toString() }
    val currentArtist = remember(playbackRevision, controller) { controller?.currentMediaItem?.mediaMetadata?.artist?.toString() }
    val isPlaying = remember(playbackRevision, controller) { controller?.isPlaying == true }
    val hasQueue = (controller?.mediaItemCount ?: 0) > 0
    val duration = controller?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
    val position = controller?.currentPosition?.coerceIn(0L, duration) ?: 0L
    val progress = if (duration > 0L) position.toFloat() / duration.toFloat() else 0f
    val artwork = controller?.currentMediaItem?.mediaMetadata?.artworkUri

    val folderRows = remember(tracks, currentDirectory) {
        val folders = linkedMapOf<String, Int>()
        val files = mutableListOf<Pair<Int, AudioItem>>()
        tracks.forEachIndexed { index, track ->
            val path = (track.relativePath ?: track.uri.lastPathSegment ?: track.title)
                .replace('\\', '/').trim('/')
            val prefix = if (currentDirectory.isBlank()) "" else currentDirectory + "/"
            if (prefix.isNotEmpty() && !path.startsWith(prefix, ignoreCase = true)) return@forEachIndexed
            val remainder = if (prefix.isEmpty()) path else path.removePrefix(prefix)
            if (remainder.isBlank()) return@forEachIndexed
            val first = remainder.substringBefore('/')
            if (remainder.contains('/')) folders[first] = (folders[first] ?: 0) + 1
            else files += index to track
        }
        folders.map { it.key to it.value }.sortedBy { it.first.lowercase() } to
            files.sortedBy { it.second.title.lowercase() }
    }

    DisposableEffect(controller) {
        if (controller == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { playbackRevision++ }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playbackRevision++ }
            override fun onPlaybackStateChanged(playbackState: Int) { playbackRevision++ }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }

    fun refreshLibrary() {
        if (scanning) return
        scanning = true
        scope.launch {
            tracks = withContext(Dispatchers.IO) { AudioLibrary().scan(context, folderUri?.let(Uri::parse)) }
            scanning = false
        }
    }
    LaunchedEffect(permissionState.value, folderUri) {
        if (permissionState.value || folderUri != null) refreshLibrary()
    }
    fun playAt(index: Int) {
        val active = controllerState.value ?: return
        val queue = tracks.map { track ->
            MediaItem.Builder().setMediaId(track.uri.toString()).setUri(track.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title)
                    .setArtist(track.artist ?: "Unknown artist").setAlbumTitle(track.album)
                    .setArtworkUri(track.artworkUri).build()).build()
        }
        if (queue.isNotEmpty()) {
            active.setMediaItems(queue, index.coerceIn(queue.indices), C.TIME_UNSET)
            active.prepare()
            active.play()
            scope.launch { pagerState.animateScrollToPage(1) }
        }
    }

    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold { contentPadding ->
            Box(Modifier.fillMaxSize().background(Ink)) {
                if (pagerState.currentPage == 1 && artwork != null) {
                    AsyncImage(
                        model = artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.48f)))
                }
                BackHandler(enabled = pagerState.currentPage > 0) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = pagerState.currentPage != 1
                ) { page ->
                    val selectedTab = when (page) { 1 -> "Playing"; 2 -> "Settings"; else -> "Library" }
                    Column(
                Modifier.fillMaxSize().padding(contentPadding)
                    .background(if (selectedTab == "Playing") Color.Transparent else Ink)
                    .focusRequester(focusRequester)
                    .onPreRotaryScrollEvent { event ->
                        if (page == 0) {
                            folderScrollAccumulator += event.verticalScrollPixels
                            var ticked = false
                            while (folderScrollAccumulator >= 24f) {
                                folderScrollAccumulator -= 24f
                                ticked = true
                            }
                            while (folderScrollAccumulator <= -24f) {
                                folderScrollAccumulator += 24f
                                ticked = true
                            }
                            if (ticked) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            scope.launch { folderListState.scrollBy(event.verticalScrollPixels) }
                        } else if (page == 1) {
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
                        }
                        true
                    }.focusable().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                if (selectedTab == "Settings") {
                    SettingsPage(onRescan = { refreshLibrary() })
                } else if (selectedTab == "Playing") {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 13.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            currentTitle ?: "Nothing playing",
                            color = Color(0xFFFFF1D6),
                            fontSize = 16.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        if (!currentArtist.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                currentArtist,
                                color = Color(0xFFD0C8BE),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                        Spacer(Modifier.height(13.dp))
                        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                            Box(
                                Modifier.fillMaxWidth().height(3.dp)
                                    .background(Color.White.copy(alpha = 0.28f), CircleShape)
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                                        .background(Color(0xFFFF7138), CircleShape)
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTime(position), color = Color(0xFFE6DAD0), fontSize = 9.sp)
                                Text(formatTime(duration), color = Color(0xFFE6DAD0), fontSize = 9.sp)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerSideControl("◀|", enabled = hasQueue) {
                                controller?.seekToPreviousMediaItem()
                            }
                            Spacer(Modifier.width(13.dp))
                            PlayerPlayPauseButton(
                                isPlaying = isPlaying,
                                enabled = hasQueue || tracks.isNotEmpty(),
                                gestureConfiguration = playPauseGesture,
                                indicatorState = playPauseGestureIndicator,
                                interactionSource = playPauseInteraction,
                                onClick = {
                                    if (isPlaying) controller?.pause()
                                    else if (hasQueue) controller?.play()
                                    else if (tracks.isNotEmpty()) playAt(0)
                                },
                                onGestureAvailable = {
                                    scope.launch { playPauseGestureIndicator.showIndicator() }
                                }
                            )
                            Spacer(Modifier.width(13.dp))
                            PlayerSideControl("|▶", enabled = hasQueue) {
                                controller?.seekToNextMediaItem()
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CompactTab("Library", true, Modifier.weight(1f)) { scope.launch { pagerState.animateScrollToPage(0) } }
                        CompactTab("Playing", false, Modifier.weight(1f)) {
                            if (hasQueue) scope.launch { pagerState.animateScrollToPage(1) }
                            else if (tracks.isNotEmpty()) playAt(0)
                        }
                    }
                    if (tracks.isEmpty()) {
                        Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            ArtworkTile(null, Modifier.size(74.dp), 34)
                            Spacer(Modifier.height(8.dp))
                            Text(if (scanning) "Finding your episodes…" else "Your library is empty",
                                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Sync podcasts to Music/Podcasts, then scan.", color = Muted, fontSize = 10.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            if (!permissionState.value) TextButton(onClick = onRequestPermission) { Text("Allow media access") }
                        }
                    } else {
                        LazyColumn(state = folderListState, modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(bottom = 6.dp)) {
                            if (currentDirectory.isNotBlank()) {
                                item(key = "up-one-level") {
                                    TextButton(
                                        onClick = { currentDirectory = currentDirectory.substringBeforeLast('/', "") },
                                        modifier = Modifier.fillMaxWidth().background(Color(0xFF252C2D), RoundedCornerShape(28.dp))
                                    ) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Text("↑", color = Color(0xFFFF7138), fontSize = 19.sp)
                                            Spacer(Modifier.width(12.dp))
                                            Text("Up one level", color = Color(0xFFF4E8CE), fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                            itemsIndexed(folderRows.first, key = { _, item -> "folder:" + item.first }) { _, folder ->
                                TextButton(
                                    onClick = { currentDirectory = if (currentDirectory.isBlank()) folder.first else currentDirectory + "/" + folder.first },
                                    modifier = Modifier.fillMaxWidth().background(Color(0xFF252C2D), RoundedCornerShape(28.dp))
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("▰", color = Color(0xFFFF7138), fontSize = 20.sp)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(folder.first, color = Color(0xFFF4E8CE), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            Text(folder.second.toString() + " items", color = Muted, fontSize = 9.sp)
                                        }
                                        Text("›", color = Color(0xFFFF7138), fontSize = 18.sp)
                                    }
                                }
                            }
                            itemsIndexed(folderRows.second, key = { _, item -> "file:" + item.second.uri.toString() }) { _, entry ->
                                val index = entry.first
                                val track = entry.second
                                TextButton(onClick = { playAt(index) },
                                    modifier = Modifier.fillMaxWidth().background(Color(0xFF252C2D), RoundedCornerShape(28.dp))) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("♫", color = Color(0xFFFF7138), fontSize = 20.sp)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(track.title, color = Color(0xFFF4E8CE), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text("Audio file", color = Muted, fontSize = 9.sp)
                                        }
                                        Text("▶", color = Color(0xFFFF7138), fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(onRescan: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text("Settings", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("PLAYBACK", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        SettingsRow("Shuffle", "Toggle from the player controls")
        SettingsRow("Repeat", "Off / repeat all")
        Text("LIBRARY", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        SettingsRow("Podcast folder", "Music / Podcasts")
        SettingsRow("Automatic scanning", "Scans when the app opens")
        TextButton(onClick = onRescan, modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp))) {
            Text("Rescan library", color = Accent, fontSize = 11.sp)
        }
        Text("CONTROLS", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        SettingsRow("Rotary crown", "Adjust playback volume")
        SettingsRow("Haptics", "Volume adjustment feedback")
        Spacer(Modifier.weight(1f))
        Text("WearOS Media Player", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun SettingsRow(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun CompactTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = modifier
            .height(31.dp)
            .background(
                if (selected) Accent.copy(alpha = 0.95f) else Color(0xFF171D2A).copy(alpha = 0.82f),
                RoundedCornerShape(50)
            )
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Ink else Color(0xFFB6C0CF),
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ArtworkTile(uri: Uri?, modifier: Modifier = Modifier, iconSize: Int = 24) {
    Box(modifier.clip(RoundedCornerShape(17.dp)).background(Color(0xFF202D40)), contentAlignment = Alignment.Center) {
        if (uri != null) AsyncImage(model = uri, contentDescription = "Episode artwork",
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text("♫", color = Accent, fontSize = iconSize.sp)
    }
}

@Composable
private fun PlayerSideControl(symbol: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                symbol,
                color = if (enabled) Color(0xFFFF7138) else Color(0xFFFF7138).copy(alpha = 0.35f),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun PlayerPlayPauseButton(
    isPlaying: Boolean,
    enabled: Boolean = true,
    gestureConfiguration: androidx.wear.compose.material3.onehandedgesture.OneHandedGestureConfiguration,
    indicatorState: OneHandedGestureClickIndicatorState,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    onGestureAvailable: () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = Modifier.size(76.dp)
            .background(Color(0xFFFF7138), CircleShape)
            .oneHandedGesture(
                gestureConfiguration = gestureConfiguration,
                interactionSource = interactionSource,
                onGestureLabel = if (isPlaying) "pause playback" else "resume playback",
                onGestureAvailable = onGestureAvailable,
                onGesture = { onClick() }
            )
    ) {
        OneHandedGestureClickIndicator(gestureConfiguration, indicatorState) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (isPlaying) "Ⅱ" else "▶", color = Color(0xFF21130D), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PlayerUtilityButton(symbol: String, description: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp).background(Color(0xFF282321).copy(alpha = 0.9f), CircleShape)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(symbol, color = Color(0xFFFF7138), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
