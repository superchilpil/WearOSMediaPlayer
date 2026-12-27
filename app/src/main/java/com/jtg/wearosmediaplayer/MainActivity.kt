package com.jtg.wearosmediaplayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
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
import com.jtg.wearosmediaplayer.library.AudioItem
import com.jtg.wearosmediaplayer.library.AudioLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val permissionState = mutableStateOf(false)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controllerState = mutableStateOf<MediaController?>(null)
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionState.value = granted
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                PlayerApp(
                    controllerState = controllerState,
                    permissionState = permissionState,
                    onRequestPermission = { requestAudioPermission() }
                )
            }
        }
        permissionState.value = hasAudioPermission()
        if (!permissionState.value) requestAudioPermission()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, com.jtg.wearosmediaplayer.playback.PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                controllerState.value = future.get()
            } catch (_: Exception) {
                controllerState.value = null
            }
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
            return
        }
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        permissionLauncher.launch(permission)
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }
}

@Composable
private fun PlayerApp(
    controllerState: MutableState<MediaController?>,
    permissionState: MutableState<Boolean>,
    onRequestPermission: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val focusRequester = remember { FocusRequester() }
    var tracks by remember { mutableStateOf(emptyList<AudioItem>()) }
    var scanning by remember { mutableStateOf(false) }
    var volumeAccumulator by remember { mutableFloatStateOf(0f) }
    val controller = controllerState.value
    val scope = rememberCoroutineScope()
    var playbackRevision by remember(controller) { mutableIntStateOf(0) }
    val currentTitle = remember(playbackRevision, controller) {
        controller?.currentMediaItem?.mediaMetadata?.title?.toString()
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

    LaunchedEffect(permissionState.value) {
        if (permissionState.value) {
            scanning = true
            tracks = withContext(Dispatchers.IO) { AudioLibrary().scan(context) }
            scanning = false
        }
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
                        .build()
                )
                .build()
        }
        if (queue.isNotEmpty()) {
            activeController.setMediaItems(queue, index.coerceIn(queue.indices), C.TIME_UNSET)
            activeController.prepare()
            activeController.play()
        }
    }

    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold {
            Column(
                Modifier
                    .fillMaxSize()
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
                    }
                    .focusable()
                    .padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                Text("Wear OS Media Player", style = MaterialTheme.typography.titleMedium)
                Text(
                    currentTitle ?: "Offline audio player",
                    maxLines = 1
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        if (isPlaying) controller?.pause()
                        else if ((controller?.mediaItemCount ?: 0) > 0) controller?.play()
                        else if (tracks.isNotEmpty()) playAt(0)
                    }) {
                        Text(if (isPlaying) "Pause" else "Play")
                    }
                    Button(onClick = { controller?.seekToPreviousMediaItem() }) { Text("Prev") }
                    Button(onClick = { controller?.seekToNextMediaItem() }) { Text("Next") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        if (!permissionState.value) onRequestPermission() else {
                            scanning = true
                            scope.launch {
                                tracks = withContext(Dispatchers.IO) { AudioLibrary().scan(context) }
                                scanning = false
                            }
                        }
                    }, enabled = !scanning) {
                        Text(if (scanning) "Scanning…" else "Scan library")
                    }
                    Button(onClick = {
                        AudioLibrary().requestPodcastFolder(context)
                    }) { Text("Add folder") }
                }
                Text("Tracks: ${tracks.size}")
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(tracks, key = { _, item -> item.uri.toString() }) { index, track ->
                        TextButton(
                            onClick = { playAt(index) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(track.title, maxLines = 1)
                                Text(track.artist ?: "Unknown artist", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
