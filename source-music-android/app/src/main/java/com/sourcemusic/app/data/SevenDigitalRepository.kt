package com.sourcemusic.app.data

import com.sourcemusic.app.data.model.ArtistBio
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.OfflineManifest
import com.sourcemusic.app.data.model.RadioStation
import com.sourcemusic.app.data.model.ReleaseReview
import com.sourcemusic.app.data.model.SearchPage
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.Track

/** The single content backend contract. Implemented by the live 7digital client and the Sandbox Preview provider. */
interface SevenDigitalRepository {
    /** True for the bundled Sandbox Preview provider (no consumer key configured). */
    val isSandboxPreview: Boolean

    /** GET /search?type=track,release,artist */
    suspend fun search(query: String, page: Int, pageSize: Int = PAGE_SIZE): SearchPage

    /** GET /user/subscription */
    suspend fun subscription(): Subscription

    /** 30 s HLS/AAC 320 kbps preview. */
    suspend fun previewStream(trackId: String): StreamGrant

    /** GET /track/stream (full-track HLS, subscribers only). */
    suspend fun fullStream(trackId: String): StreamGrant

    /** GET /track/manifest (Widevine/PlayReady DRM) for Save for Offline. */
    suspend fun offlineManifest(trackId: String): OfflineManifest

    /** GET /user/purchases */
    suspend fun purchases(): List<LockerItem>

    /** GET /user/locker */
    suspend fun locker(): List<LockerItem>

    suspend fun artistBio(artistId: String): ArtistBio?
    suspend fun releaseReview(releaseId: String): ReleaseReview?
    suspend fun radioStations(): List<RadioStation>
    suspend fun radioTracks(stationId: String): List<Track>

    companion object {
        const val PAGE_SIZE = 50
    }
}
