package com.sourcemusic.app.data

import com.sourcemusic.app.data.local.ArtistBioEntity
import com.sourcemusic.app.data.local.ArtworkEntity
import com.sourcemusic.app.data.local.MetadataDao
import com.sourcemusic.app.data.local.ReleaseReviewEntity
import com.sourcemusic.app.data.model.Artwork

/** Read-through Room cache for artist bios, release reviews and 600/1200 artwork URLs. */
class MetadataCache(
    private val repo: SevenDigitalRepository,
    private val dao: MetadataDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 7L * 24 * 60 * 60 * 1000,
) {
    suspend fun artistBio(artistId: String): String? {
        dao.artistBio(artistId)?.takeIf { clock() - it.cachedAtEpochMs < maxAgeMs }?.let { return it.text }
        val fresh = runCatching { repo.artistBio(artistId) }.getOrNull() ?: return dao.artistBio(artistId)?.text
        dao.upsertArtistBio(ArtistBioEntity(artistId, fresh.text, clock()))
        return fresh.text
    }

    suspend fun releaseReview(releaseId: String): String? {
        dao.releaseReview(releaseId)?.takeIf { clock() - it.cachedAtEpochMs < maxAgeMs }?.let { return it.text }
        val fresh = runCatching { repo.releaseReview(releaseId) }.getOrNull() ?: return dao.releaseReview(releaseId)?.text
        dao.upsertReleaseReview(ReleaseReviewEntity(releaseId, fresh.text, clock()))
        return fresh.text
    }

    suspend fun rememberArtwork(ownerId: String, artwork: Artwork) {
        dao.upsertArtwork(ArtworkEntity(ownerId, artwork.large600, artwork.xl1200, clock()))
    }
}
