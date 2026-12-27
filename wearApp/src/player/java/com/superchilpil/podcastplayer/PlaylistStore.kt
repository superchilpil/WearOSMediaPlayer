package com.superchilpil.podcastplayer

import android.content.Context

class PlaylistStore(context: Context) {
    private val preferences = context.getSharedPreferences("podcast_playlists", Context.MODE_PRIVATE)
    private fun key(name: String) = "playlist:$name"

    fun all(): Map<String, Set<Long>> = preferences.all
        .filterKeys { it.startsWith("playlist:") }
        .mapKeys { it.key.removePrefix("playlist:") }
        .mapValues { (_, value) -> value.toString().split(',').mapNotNull(String::toLongOrNull).toSet() }
        .toSortedMap(String.CASE_INSENSITIVE_ORDER)

    fun create(name: String): Boolean {
        val clean = name.trim().take(48)
        if (clean.isBlank() || all().keys.any { it.equals(clean, true) }) return false
        preferences.edit().putString(key(clean), "").apply()
        return true
    }

    fun add(playlist: String, episodeId: Long) {
        val ids = all()[playlist].orEmpty() + episodeId
        preferences.edit().putString(key(playlist), ids.joinToString(",")).apply()
    }

    fun remove(playlist: String, episodeId: Long) {
        val ids = all()[playlist].orEmpty() - episodeId
        preferences.edit().putString(key(playlist), ids.joinToString(",")).apply()
    }

    fun delete(playlist: String) {
        preferences.edit().remove(key(playlist)).apply()
    }
}
