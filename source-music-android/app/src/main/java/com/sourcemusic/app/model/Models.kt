package com.sourcemusic.app.model

import com.sourcemusic.app.compliance.Policy

/** Source Music plays YouTube Music only. */
enum class MusicSource(
    val label: String,
    val shortLabel: String,
    val offlineAllowed: Boolean,
    val policyNotice: String,
) {
    YOUTUBE("YouTube Music", "YouTube Music", false, Policy.YOUTUBE_NOTICE);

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
    /** YouTube video id, played only inside the visible official IFrame Player. */
    val youtubeVideoId: String? = null,
    /**
     * App-private file path for a legacy offline file saved by an older app version. New saves are
     * library bookmarks only because YouTube Music controls downloads.
     */
    val localPath: String? = null,
) {
    val key: String get() = source.name + ":" + id
    val canSaveToLibrary: Boolean get() = Policy.canSaveToLibrary(this)
    val isLocalAudioFile: Boolean get() = !localPath.isNullOrBlank()
}

data class SearchResult(val tracks: List<Track>, val message: String? = null)
