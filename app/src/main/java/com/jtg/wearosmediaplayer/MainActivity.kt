package com.jtg.wearosmediaplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.Title
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.MaterialTheme
import com.jtg.wearosmediaplayer.library.AudioItem
import com.jtg.wearosmediaplayer.library.AudioLibrary

class MainActivity : ComponentActivity() {
    private val library = AudioLibrary()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var tracks by remember { mutableStateOf(emptyList<AudioItem>()) }
                AppScaffold(timeText = { TimeText() }) {
                    ScreenScaffold {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Title { Text("Media Player") }
                            Text("Offline audio")
                            Button(onClick = { tracks = library.scan(this@MainActivity) }) {
                                Text("Scan library")
                            }
                            Button(onClick = { library.requestPodcastFolder(this@MainActivity) }) {
                                Text("Add Podcasts folder")
                            }
                            LazyColumn {
                                items(tracks.take(40)) { track ->
                                    TextButton(onClick = { /* Playback controller is the next milestone. */ }) {
                                        Text(track.title)
                                    }
                                }
                            }
                            Text("Found: ${tracks.size} tracks")
                        }
                    }
                }
            }
        }
    }
}
