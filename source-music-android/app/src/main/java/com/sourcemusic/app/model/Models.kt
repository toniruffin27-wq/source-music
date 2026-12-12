package com.sourcemusic.app.model

import com.sourcemusic.app.compliance.Policy

/** The three browse/search sources. YouTube Data API is the default on first launch. */
enum class MusicSource(
    val label: String,
    val shortLabel: String,
    val offlineAllowed: Boolean,
    val policyNotice: String,
) {
    YOUTUBE("YouTube Data API", "YouTube", false, Policy.YOUTUBE_NOTICE),
    SOUNDCLOUD("SoundCloud API", "SoundCloud", false, Policy.SOUNDCLOUD_NOTICE),
    JAMENDO("Jamendo API", "Jamendo", true, Policy.JAMENDO_BADGE);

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
    /** Direct audio URL (SoundCloud / Jamendo / bundled demo). Never set for YouTube. */
    val streamUrl: String? = null,
    /** YouTube video id, played only inside the visible embedded IFrame Player. */
    val youtubeVideoId: String? = null,
    /** Jamendo audiodownload URL. */
    val downloadUrl: String? = null,
    /** Jamendo audiodownload_allowed. */
    val downloadAllowed: Boolean = false,
    val isDemo: Boolean = false,
    /** App-private file path once saved for offline (Jamendo only). */
    val localPath: String? = null,
) {
    val key: String get() = source.name + ":" + id
    val canSaveOffline: Boolean get() = Policy.canSaveOffline(this)
}

data class SearchResult(val tracks: List<Track>, val isDemo: Boolean, val message: String? = null)
