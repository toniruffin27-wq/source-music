package com.sourcemusic.app.model

import com.sourcemusic.app.compliance.Policy

/** Source Music plays YouTube Music only. */
enum class MusicSource(
    val label: String,
    val shortLabel: String,
    val offlineAllowed: Boolean,
    val policyNotice: String,
) {
    YOUTUBE("YouTube Music", "YouTube Music", true, Policy.YOUTUBE_NOTICE);

    companion object {
        val DEFAULT = YOUTUBE
    }
}

data class Track(
    val id: String,
    val source: MusicSource,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val durationSec: Int = 0,
    /** YouTube video id. Audio plays through the native engine when available; the official IFrame Player is the fallback. */
    val youtubeVideoId: String? = null,
    /** App-private file path for a downloaded or migrated offline audio file. */
    val localPath: String? = null,
    /** True when a cloud backup included this track's library metadata. */
    val cloudBacked: Boolean = false,
) {
    val key: String get() = source.name + ":" + id
    val canSaveToLibrary: Boolean get() = Policy.canSaveToLibrary(this)
    val isLocalAudioFile: Boolean get() = !localPath.isNullOrBlank()
    val streamUrl: String? get() = youtubeVideoId?.let { "https://music.youtube.com/watch?v=" + it }
}

data class YouTubePlaylist(
    val id: String,
    val title: String,
    val artist: String = "YouTube Music",
    val artworkUrl: String? = null,
    val itemCount: Int = 0,
)

data class SearchResult(
    val tracks: List<Track> = emptyList(),
    val message: String? = null,
    val nextPageToken: String? = null,
    val playlists: List<YouTubePlaylist> = emptyList(),
)

enum class SearchType { VIDEOS, PLAYLISTS }
