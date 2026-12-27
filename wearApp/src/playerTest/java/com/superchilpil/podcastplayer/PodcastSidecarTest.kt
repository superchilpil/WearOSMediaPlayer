package com.superchilpil.podcastplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PodcastSidecarTest {
    @Test
    fun parsesPodcastManagerSchemaVersionOne() {
        val sidecar = PodcastSidecar.parse(
            """
            {
              "schemaVersion": 1,
              "provider": "youtube",
              "videoId": "abc123",
              "title": "Episode title",
              "channelName": "Example Channel",
              "playlist": { "id": "42", "title": "My Podcast" },
              "thumbnail": "../thumbnails/abc123.jpg",
              "audioFile": "../../My Podcast/Episode [abc123].mp3"
            }
            """.trimIndent(),
            "abc123.json",
        )

        assertNotNull(sidecar)
        assertEquals(1, sidecar!!.schemaVersion)
        assertEquals("abc123", sidecar.videoId)
        assertEquals("Episode title", sidecar.title)
        assertEquals("Example Channel", sidecar.channelName)
        assertEquals("My Podcast", sidecar.playlistTitle)
        assertEquals("../thumbnails/abc123.jpg", sidecar.thumbnail)
        assertEquals("abc123.jpg", sidecar.thumbnailName)
        assertEquals("../../My Podcast/Episode [abc123].mp3", sidecar.audioFile)
    }

    @Test
    fun fallsBackToManifestNameWhenVideoIdIsMissing() {
        val sidecar = PodcastSidecar.parse("""{"title":"Legacy"}""", "legacy-id.json")
        assertEquals("legacy-id", sidecar?.videoId)
    }

    @Test
    fun ignoresMalformedJson() {
        assertNull(PodcastSidecar.parse("{not-json", "broken.json"))
    }

    @Test
    fun supportsLegacyFlatPlaylistText() {
        val sidecar = PodcastSidecar.parse(
            """{"playlist":"Old playlist","channel":"Old channel"}""",
            "old.json",
        )
        assertEquals("Old playlist", sidecar?.playlistTitle)
    }
}
