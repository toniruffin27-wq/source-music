package com.sourcemusic.app.offline

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.dash.DashUtil
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.OfflineLicenseHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.OfflineManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.Executors

/** Offline DRM license acquisition + renewal (license caching for offline playback). */
interface DrmLicenseCache {
    suspend fun acquire(manifest: OfflineManifest): ByteArray?
    suspend fun renew(scheme: DrmScheme, licenseUrl: String, keySetId: ByteArray): ByteArray
}

/** Persists encrypted DRM segments for a manifest; returns the app-private location. */
interface SegmentStore {
    suspend fun persist(manifest: OfflineManifest, keySetId: ByteArray?): String
    suspend fun remove(trackId: String)
}

/** Stores DRM-free files 7digital delivers for owned locker tracks, privately (no export). */
interface OwnedFileStore {
    suspend fun persist(item: LockerItem): String
}

class MediaDrmLicenseCache : DrmLicenseCache {
    private val http = DefaultHttpDataSource.Factory()

    private fun helper(scheme: DrmScheme, licenseUrl: String): OfflineLicenseHelper {
        val uuid = if (scheme == DrmScheme.PLAYREADY) C.PLAYREADY_UUID else C.WIDEVINE_UUID
        val manager = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .build(HttpMediaDrmCallback(licenseUrl, http))
        return OfflineLicenseHelper(manager, DrmSessionEventListener.EventDispatcher())
    }

    override suspend fun acquire(manifest: OfflineManifest): ByteArray? = withContext(Dispatchers.IO) {
        if (manifest.drm.scheme == DrmScheme.NONE) return@withContext null
        val dataSource = http.createDataSource()
        val dash = DashUtil.loadManifest(dataSource, Uri.parse(manifest.manifestUrl))
        val format = DashUtil.loadFormatWithDrmInitData(dataSource, dash.getPeriod(0))
            ?: error("Manifest has no DRM init data")
        val helper = helper(manifest.drm.scheme, manifest.drm.licenseUrl)
        try { helper.downloadLicense(format) } finally { helper.release() }
    }

    override suspend fun renew(scheme: DrmScheme, licenseUrl: String, keySetId: ByteArray): ByteArray = withContext(Dispatchers.IO) {
        val helper = helper(scheme, licenseUrl)
        try { helper.renewLicense(keySetId) } finally { helper.release() }
    }
}

class Media3SegmentStore(private val context: Context) : SegmentStore {
    private val manager: DownloadManager by lazy {
        DownloadManager(
            context.applicationContext,
            OfflineCache.databaseProvider(context),
            OfflineCache.get(context),
            DefaultHttpDataSource.Factory(),
            Executors.newFixedThreadPool(2),
        ).apply { resumeDownloads() }
    }

    override suspend fun persist(manifest: OfflineManifest, keySetId: ByteArray?): String = withContext(Dispatchers.Main) {
        val mime = if (manifest.manifestUrl.contains(".m3u8")) MimeTypes.APPLICATION_M3U8 else MimeTypes.APPLICATION_MPD
        val request = DownloadRequest.Builder(manifest.trackId, Uri.parse(manifest.manifestUrl))
            .setMimeType(mime)
            .apply { keySetId?.let { setKeySetId(it) } }
            .build()
        manager.addDownload(request)
        File(OfflineCache.dir(context), manifest.trackId).absolutePath
    }

    override suspend fun remove(trackId: String) = withContext(Dispatchers.Main) { manager.removeDownload(trackId) }
}

class PrivateOwnedFileStore(private val context: Context, private val client: OkHttpClient) : OwnedFileStore {
    override suspend fun persist(item: LockerItem): String = withContext(Dispatchers.IO) {
        val url = item.drmFreeUrl ?: error("No DRM-free file for this track")
        val dir = File(context.filesDir, "offline_owned").apply { mkdirs() }
        val ext = if (item.formats.any { it.equals("FLAC", true) } && url.contains("flac", true)) "flac" else "mp3"
        val out = File(dir, "${item.track.id}.$ext")
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body!!.byteStream().use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        out.absolutePath
    }
}

/** Sandbox Preview stores: deterministic, no network, private storage only. */
class SandboxLicenseCache : DrmLicenseCache {
    override suspend fun acquire(manifest: OfflineManifest): ByteArray = "sandbox-keyset-${manifest.trackId}".toByteArray()
    override suspend fun renew(scheme: DrmScheme, licenseUrl: String, keySetId: ByteArray): ByteArray = keySetId
}

class SandboxSegmentStore(private val context: Context) : SegmentStore {
    private fun dir() = File(context.filesDir, "offline_drm_sandbox")
    override suspend fun persist(manifest: OfflineManifest, keySetId: ByteArray?): String = withContext(Dispatchers.IO) {
        val f = File(dir().apply { mkdirs() }, "${manifest.trackId}.seg")
        f.writeText("sandbox-encrypted-segment:${manifest.trackId}")
        f.absolutePath
    }
    override suspend fun remove(trackId: String) { withContext(Dispatchers.IO) { File(dir(), "$trackId.seg").delete() } }
}

class SandboxOwnedFileStore(private val context: Context) : OwnedFileStore {
    override suspend fun persist(item: LockerItem): String = withContext(Dispatchers.IO) {
        val f = File(File(context.filesDir, "offline_owned").apply { mkdirs() }, "${item.track.id}.sandbox")
        f.writeText("sandbox-owned:${item.track.id}")
        f.absolutePath
    }
}
