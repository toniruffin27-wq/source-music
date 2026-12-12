package com.sourcemusic.app.data.model

/** 7digital artwork URLs carry a size suffix (e.g. ..._200.jpg). We derive every size we need from one URL. */
data class Artwork(val small200: String, val large600: String, val xl1200: String) {
    companion object {
        private val SIZE = Regex("_(\\d+)\\.(jpg|jpeg|png)$", RegexOption.IGNORE_CASE)
        fun fromAnySize(url: String): Artwork {
            if (url.isBlank()) return Artwork("", "", "")
            fun sized(px: Int) = if (SIZE.containsMatchIn(url)) url.replace(SIZE) { "_${px}.${it.groupValues[2]}" } else url
            return Artwork(sized(200), sized(600), sized(1200))
        }
    }
}

data class Track(
    val id: String,
    val title: String,
    val artistId: String,
    val artistName: String,
    val releaseId: String,
    val releaseTitle: String,
    val durationSec: Int,
    val explicit: Boolean,
    val priceTier: String,
    val artwork: Artwork,
)

data class Release(
    val id: String,
    val title: String,
    val artistName: String,
    val year: String,
    val explicit: Boolean,
    val priceTier: String,
    val artwork: Artwork,
)

data class Artist(val id: String, val name: String, val artwork: Artwork)

sealed interface SearchItem {
    val id: String
    data class TrackItem(val track: Track) : SearchItem { override val id get() = "track-${track.id}" }
    data class ReleaseItem(val release: Release) : SearchItem { override val id get() = "release-${release.id}" }
    data class ArtistItem(val artist: Artist) : SearchItem { override val id get() = "artist-${artist.id}" }
}

data class SearchPage(val items: List<SearchItem>, val page: Int, val pageSize: Int, val totalItems: Int) {
    val hasMore: Boolean get() = page * pageSize < totalItems
}

enum class SubscriptionStatus { ACTIVE, LAPSED, NONE }

data class Subscription(val status: SubscriptionStatus, val planName: String = "", val expiresAtEpochMs: Long? = null)

enum class DrmScheme { WIDEVINE, PLAYREADY, NONE }

data class DrmInfo(val scheme: DrmScheme, val licenseUrl: String)

/** A playable stream. Previews are capped at [maxDurationMs] (30 s). */
data class StreamGrant(
    val trackId: String,
    val url: String,
    val isPreview: Boolean,
    val maxDurationMs: Long? = null,
    val drm: DrmInfo? = null,
)

/** Result of /track/manifest: DRM-protected HLS/DASH manifest for Save for Offline. */
data class OfflineManifest(
    val trackId: String,
    val manifestUrl: String,
    val drm: DrmInfo,
    val licenseDurationDays: Int = 30,
)

/** An owned track from /user/locker or /user/purchases. [drmFreeUrl] is set only where 7digital delivers MP3/FLAC. */
data class LockerItem(val track: Track, val formats: List<String>, val drmFreeUrl: String?)

data class ArtistBio(val artistId: String, val text: String)
data class ReleaseReview(val releaseId: String, val text: String)
data class RadioStation(val id: String, val name: String, val seedDescription: String)

const val PREVIEW_LIMIT_MS = 30_000L

fun formatDuration(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
