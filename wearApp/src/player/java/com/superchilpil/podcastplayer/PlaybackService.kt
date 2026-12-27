package com.superchilpil.podcastplayer

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences by lazy { getSharedPreferences("playback_state", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build()
        mediaSession = MediaSession.Builder(this, player).build()
        restoreQueue()
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = saveQueue()
            override fun onPlaybackStateChanged(playbackState: Int) = saveQueue()
            override fun onIsPlayingChanged(isPlaying: Boolean) = saveQueue()
        })
        serviceScope.launch {
            while (isActive) {
                delay(5_000)
                saveQueue()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = mediaSession

    private fun restoreQueue() {
        val raw = preferences.getString(KEY_QUEUE, null) ?: return
        val saved = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val items = (0 until saved.length()).mapNotNull { index ->
            val row = saved.optJSONObject(index) ?: return@mapNotNull null
            val uri = row.optString("uri").takeIf(String::isNotBlank) ?: return@mapNotNull null
            MediaItem.Builder().setMediaId(uri).setUri(Uri.parse(uri)).setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(row.optString("title"))
                    .setArtist(row.optString("artist"))
                    .setAlbumTitle(row.optString("album"))
                    .setArtworkUri(row.optString("artwork").takeIf(String::isNotBlank)?.let(Uri::parse))
                    .build(),
            ).build()
        }
        if (items.isNotEmpty()) {
            val index = preferences.getInt(KEY_INDEX, 0).coerceIn(items.indices)
            val position = preferences.getLong(KEY_POSITION, 0L).coerceAtLeast(0L)
            player.setMediaItems(items, index, position)
            player.prepare()
            player.playWhenReady = false
        }
    }

    private fun saveQueue() {
        if (!::player.isInitialized) return
        if (player.mediaItemCount == 0) {
            preferences.edit().remove(KEY_QUEUE).remove(KEY_INDEX).remove(KEY_POSITION).apply()
            return
        }
        val rows = JSONArray()
        repeat(player.mediaItemCount) { index ->
            val item = player.getMediaItemAt(index)
            val uri = item.localConfiguration?.uri?.toString() ?: return@repeat
            rows.put(JSONObject()
                .put("uri", uri)
                .put("title", item.mediaMetadata.title?.toString().orEmpty())
                .put("artist", item.mediaMetadata.artist?.toString().orEmpty())
                .put("album", item.mediaMetadata.albumTitle?.toString().orEmpty())
                .put("artwork", item.mediaMetadata.artworkUri?.toString().orEmpty()))
        }
        preferences.edit()
            .putString(KEY_QUEUE, rows.toString())
            .putInt(KEY_INDEX, player.currentMediaItemIndex.coerceAtLeast(0))
            .putLong(KEY_POSITION, player.currentPosition.coerceAtLeast(0L))
            .apply()
    }

    override fun onDestroy() {
        saveQueue()
        serviceScope.cancel()
        mediaSession.release()
        player.release()
        super.onDestroy()
    }

    private companion object {
        const val KEY_QUEUE = "queue"
        const val KEY_INDEX = "index"
        const val KEY_POSITION = "position"
    }
}
