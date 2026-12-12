package com.sourcemusic.app.offline

import android.util.Base64
import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.local.OfflineDao
import com.sourcemusic.app.data.local.OfflineTrackEntity
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.Track
import com.sourcemusic.app.entitlement.EntitlementGate
import com.sourcemusic.app.entitlement.OfflineDecision
import kotlinx.coroutines.flow.Flow

sealed interface SaveResult {
    data class Saved(val trackId: String) : SaveResult
    data class Denied(val reason: String) : SaveResult
    data class Failed(val reason: String) : SaveResult
}

/** "Save for Offline": entitlement check -> /track/manifest -> offline license -> encrypted segments -> Room -> 30-day renewal. */
class OfflineManager(
    private val repo: SevenDigitalRepository,
    private val gate: EntitlementGate,
    private val dao: OfflineDao,
    private val licenseCache: DrmLicenseCache,
    private val segmentStore: SegmentStore,
    private val ownedFileStore: OwnedFileStore,
    private val renewalScheduler: RenewalScheduling,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val savedTracks: Flow<List<OfflineTrackEntity>> = dao.observeAll()

    suspend fun saveForOffline(track: Track): SaveResult {
        when (val decision = gate.checkSaveForOffline()) {
            is OfflineDecision.Denied -> return SaveResult.Denied(decision.reason)
            OfflineDecision.Allowed -> Unit
        }
        return try {
            val manifest = repo.offlineManifest(track.id)
            val keySetId = licenseCache.acquire(manifest)
            val path = segmentStore.persist(manifest, keySetId)
            dao.upsert(
                OfflineTrackEntity(
                    trackId = track.id,
                    title = track.title,
                    artistName = track.artistName,
                    artworkUrl600 = track.artwork.large600,
                    manifestUrl = manifest.manifestUrl,
                    drmScheme = manifest.drm.scheme.name,
                    licenseUrl = manifest.drm.licenseUrl,
                    keySetIdBase64 = keySetId?.let { Base64.encodeToString(it, Base64.NO_WRAP) },
                    licenseExpiresAtEpochMs = clock() + manifest.licenseDurationDays * DAY_MS,
                    localPath = path,
                    drmFreeOwned = false,
                    savedAtEpochMs = clock(),
                ),
            )
            renewalScheduler.ensureScheduled()
            SaveResult.Saved(track.id)
        } catch (e: Exception) {
            SaveResult.Failed(e.message ?: "Save for Offline failed")
        }
    }

    /** Owned locker tracks: DRM-free MP3/FLAC kept in private storage (no export), else falls back to DRM path. */
    suspend fun saveOwned(item: LockerItem): SaveResult {
        if (item.drmFreeUrl == null) return saveForOffline(item.track)
        return try {
            val path = ownedFileStore.persist(item)
            dao.upsert(
                OfflineTrackEntity(
                    trackId = item.track.id, title = item.track.title, artistName = item.track.artistName,
                    artworkUrl600 = item.track.artwork.large600, manifestUrl = item.drmFreeUrl,
                    drmScheme = DrmScheme.NONE.name, licenseUrl = "", keySetIdBase64 = null,
                    licenseExpiresAtEpochMs = Long.MAX_VALUE, localPath = path, drmFreeOwned = true,
                    savedAtEpochMs = clock(),
                ),
            )
            SaveResult.Saved(item.track.id)
        } catch (e: Exception) {
            SaveResult.Failed(e.message ?: "Save for Offline failed")
        }
    }

    suspend fun remove(trackId: String) {
        segmentStore.remove(trackId)
        dao.delete(trackId)
    }

    /** Called by the 30-day WorkManager job. Returns number of licenses renewed. Lapsed subscriptions are not renewed. */
    suspend fun renewAllLicenses(): Int {
        if (gate.checkSaveForOffline() != OfflineDecision.Allowed) return 0
        var renewed = 0
        for (e in dao.all()) {
            if (e.drmFreeOwned) continue
            val keySet = e.keySetIdBase64?.let { Base64.decode(it, Base64.NO_WRAP) } ?: continue
            val fresh = licenseCache.renew(DrmScheme.valueOf(e.drmScheme), e.licenseUrl, keySet)
            dao.upsert(
                e.copy(
                    keySetIdBase64 = Base64.encodeToString(fresh, Base64.NO_WRAP),
                    licenseExpiresAtEpochMs = clock() + 30 * DAY_MS,
                ),
            )
            renewed++
        }
        return renewed
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
