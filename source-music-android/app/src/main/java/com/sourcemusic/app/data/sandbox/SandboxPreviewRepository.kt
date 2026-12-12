package com.sourcemusic.app.data.sandbox

import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.model.Artist
import com.sourcemusic.app.data.model.ArtistBio
import com.sourcemusic.app.data.model.Artwork
import com.sourcemusic.app.data.model.DrmInfo
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.OfflineManifest
import com.sourcemusic.app.data.model.PREVIEW_LIMIT_MS
import com.sourcemusic.app.data.model.RadioStation
import com.sourcemusic.app.data.model.Release
import com.sourcemusic.app.data.model.ReleaseReview
import com.sourcemusic.app.data.model.SearchItem
import com.sourcemusic.app.data.model.SearchPage
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.model.Track

/**
 * Sandbox Preview provider: used when SEVEN_DIGITAL_CONSUMER_KEY is blank so the UI and the automated
 * Search -> Play -> Save for Offline round-trip work before 7digital sandbox keys are added.
 * Clearly labelled in the UI. All audio is a short bundled tone; no network calls are made.
 */
class SandboxPreviewRepository(
    var subscriptionStatus: SubscriptionStatus = SubscriptionStatus.ACTIVE,
) : SevenDigitalRepository {

    override val isSandboxPreview: Boolean = true

    private val catalog: List<Track> = buildList {
        val words = listOf("Peach Sky", "Morning Light", "Golden Hour", "Sky Bridge", "Ember Road", "Quiet Tide", "North Star", "Velvet Rain")
        val artists = listOf("Sandbox Ensemble", "Preview Trio", "Demo Collective")
        for (i in 1..120) {
            val artistIndex = i % artists.size
            add(
                Track(
                    id = "sandbox-track-$i",
                    title = "${words[i % words.size]} $i",
                    artistId = "sandbox-artist-$artistIndex",
                    artistName = artists[artistIndex],
                    releaseId = "sandbox-release-${i / 10}",
                    releaseTitle = "Sandbox Sessions Vol. ${i / 10 + 1}",
                    durationSec = 150 + (i * 7) % 120,
                    explicit = i % 5 == 0,
                    priceTier = if (i % 3 == 0) "Tier B" else "Tier A",
                    artwork = Artwork.fromAnySize("https://artwork.sandbox.invalid/sleeve/${i}_200.jpg"),
                ),
            )
        }
    }

    override suspend fun search(query: String, page: Int, pageSize: Int): SearchPage {
        val q = query.trim().lowercase()
        val tracks = catalog.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artistName.lowercase().contains(q) }
        val releases = tracks.map { it.releaseId }.distinct().map { rid ->
            val t = tracks.first { it.releaseId == rid }
            SearchItem.ReleaseItem(Release(rid, t.releaseTitle, t.artistName, "2026", false, "Tier A", t.artwork))
        }
        val artists = tracks.map { it.artistId }.distinct().map { aid ->
            val t = tracks.first { it.artistId == aid }
            SearchItem.ArtistItem(Artist(aid, t.artistName, t.artwork))
        }
        val all: List<SearchItem> = tracks.map { SearchItem.TrackItem(it) } + releases + artists
        val from = ((page - 1) * pageSize).coerceAtMost(all.size)
        val to = (from + pageSize).coerceAtMost(all.size)
        return SearchPage(all.subList(from, to), page, pageSize, all.size)
    }

    override suspend fun subscription() = Subscription(subscriptionStatus, "Sandbox Preview Plan")

    override suspend fun previewStream(trackId: String) =
        StreamGrant(trackId, SANDBOX_AUDIO, isPreview = true, maxDurationMs = PREVIEW_LIMIT_MS)

    override suspend fun fullStream(trackId: String) = StreamGrant(trackId, SANDBOX_AUDIO, isPreview = false)

    override suspend fun offlineManifest(trackId: String) = OfflineManifest(
        trackId = trackId,
        manifestUrl = SANDBOX_AUDIO,
        drm = DrmInfo(DrmScheme.NONE, ""),
    )

    override suspend fun purchases(): List<LockerItem> =
        catalog.take(3).map { LockerItem(it, listOf("MP3 320", "FLAC"), drmFreeUrl = SANDBOX_AUDIO) }

    override suspend fun locker(): List<LockerItem> = purchases()

    override suspend fun artistBio(artistId: String) = ArtistBio(artistId, "Sandbox Preview biography for $artistId.")
    override suspend fun releaseReview(releaseId: String) = ReleaseReview(releaseId, "Sandbox Preview review for $releaseId.")

    override suspend fun radioStations() = listOf(
        RadioStation("sandbox-radio-1", "Peach Sky Radio", "Warm sandbox picks"),
        RadioStation("sandbox-radio-2", "Night Drive", "Low-key sandbox tracks"),
    )

    override suspend fun radioTracks(stationId: String): List<Track> =
        if (stationId.endsWith("1")) catalog.take(10) else catalog.drop(10).take(10)

    fun trackById(id: String): Track? = catalog.firstOrNull { it.id == id }

    companion object {
        const val SANDBOX_AUDIO = "asset:///sandbox/sandbox_tone.wav"
    }
}
