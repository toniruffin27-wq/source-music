package com.sourcemusic.app.ui

import android.util.Base64
import com.sourcemusic.app.data.local.OfflineDao
import com.sourcemusic.app.data.model.DrmInfo
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Track
import com.sourcemusic.app.entitlement.EntitlementGate
import com.sourcemusic.app.entitlement.PlaybackDecision
import com.sourcemusic.app.offline.OfflineManager
import com.sourcemusic.app.offline.SaveResult
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.playback.QueueEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class PlayerViewModel(
    private val gate: EntitlementGate,
    val engine: PlaybackEngine,
    private val offline: OfflineManager,
    private val offlineDao: OfflineDao,
    private val scope: CoroutineScope,
) {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Entitlement is checked for every item before it is queued. */
    fun play(track: Track, queue: List<Track> = listOf(track)) {
        scope.launch {
            val start = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            val window = queue.drop(start).take(QUEUE_WINDOW)
            val entries = window.map { t -> entryFor(t) }
            engine.playQueue(entries, 0)
            val first = entries.first()
            _message.value = if (first.grant.isPreview) "30s Preview" else "Full track"
        }
    }

    private suspend fun entryFor(t: Track): QueueEntry {
        val saved = offlineDao.byId(t.id)
        if (saved != null && saved.drmFreeOwned) {
            return QueueEntry(t, StreamGrant(t.id, File(saved.localPath).toURI().toString(), isPreview = false))
        }
        return when (val d = gate.resolvePlayback(t.id)) {
            is PlaybackDecision.Preview -> QueueEntry(t, d.grant)
            is PlaybackDecision.Full -> if (saved?.keySetIdBase64 != null) {
                QueueEntry(
                    t,
                    StreamGrant(t.id, saved.manifestUrl, false, null, DrmInfo(DrmScheme.valueOf(saved.drmScheme), saved.licenseUrl)),
                    Base64.decode(saved.keySetIdBase64, Base64.NO_WRAP),
                )
            } else QueueEntry(t, d.grant)
        }
    }

    fun saveForOffline(track: Track) {
        scope.launch { _message.value = describe(offline.saveForOffline(track)) }
    }

    fun saveOwned(item: LockerItem) {
        scope.launch { _message.value = describe(offline.saveOwned(item)) }
    }

    private fun describe(r: SaveResult) = when (r) {
        is SaveResult.Saved -> "Saved for Offline"
        is SaveResult.Denied -> r.reason
        is SaveResult.Failed -> "Could not save: ${r.reason}"
    }

    companion object {
        const val QUEUE_WINDOW = 10
    }
}
