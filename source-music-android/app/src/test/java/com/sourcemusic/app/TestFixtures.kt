package com.sourcemusic.app

import com.sourcemusic.app.assistant.MusicAssistant
import com.sourcemusic.app.audio.AudioExtractor
import com.sourcemusic.app.cloud.BackupManager
import com.sourcemusic.app.cloud.CloudBackupClient
import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.data.HttpPoster
import com.sourcemusic.app.data.HttpResponse
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.offline.HistoryStore
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.offline.PlaylistStore
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.settings.PlaybackSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.io.IOException

object TestFixtures {
    val tracks = listOf(
        Track("yt1", MusicSource.YOUTUBE, "Golden Hour", "Kate Radio", durationSec = 180, youtubeVideoId = "yt1"),
        Track("yt2", MusicSource.YOUTUBE, "Peach Sky", "Kate Radio", durationSec = 200, youtubeVideoId = "yt2"),
        Track("yt3", MusicSource.YOUTUBE, "Night Geometry", "Kate Radio", durationSec = 240, youtubeVideoId = "yt3"),
    )

    val noNetwork = HttpGetter { _, _ -> throw IOException("network disabled in tests") }

    class FakeAudioExtractor(private val fail: Boolean = false) : AudioExtractor {
        val extracted = mutableListOf<String>()
        var updateCalls = 0

        override fun extract(videoId: String, destination: File, onProgress: (Float) -> Unit) {
            extracted += videoId
            onProgress(0.5f)
            if (fail) throw IOException("extract failed in tests")
            destination.parentFile?.mkdirs()
            destination.writeBytes(ByteArray(128) { it.toByte() })
            onProgress(1f)
        }

        override fun update(): String {
            updateCalls++
            return "Audio engine updated in tests"
        }
    }

    class FakeCatalog(
        private val tracks: List<Track> = TestFixtures.tracks,
        private val fail: Boolean = false,
    ) : MusicCatalog {
        override val source: MusicSource = MusicSource.YOUTUBE
        override fun search(query: String): SearchResult {
            if (fail) throw IOException("network disabled in tests")
            val q = query.trim()
            val found = if (q.isEmpty()) tracks else tracks.filter {
                it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
            }
            return SearchResult(found)
        }
    }

    fun catalogs(catalog: MusicCatalog = FakeCatalog()): Map<MusicSource, MusicCatalog> =
        mapOf(MusicSource.YOUTUBE to catalog)

    fun container(
        dir: File,
        engine: FakePlaybackEngine,
        scope: CoroutineScope,
        io: CoroutineDispatcher,
        catalog: MusicCatalog = FakeCatalog(),
        reporter: EcoIssueReporter? = null,
        settings: PlaybackSettings = InMemoryPlaybackSettings(),
        extractor: AudioExtractor? = FakeAudioExtractor(),
        keys: InMemoryApiKeyStore = InMemoryApiKeyStore(),
    ): AppContainer {
        val offline = OfflineLibrary(dir)
        val playlists = PlaylistStore(dir)
        val history = HistoryStore(dir)
        val controller = MusicController(
            catalogs(catalog), engine, offline, scope, io,
            session = null, reporter = reporter, settings = settings,
            extractor = extractor, cacheDir = File(dir, "cache"),
            history = history, playlists = playlists,
        )
        val fakeHttp = HttpPoster { _, _, _ -> HttpResponse(200, "{}") }
        val fakeGet = HttpGetter { _, _ -> "{}" }
        val assistant = MusicAssistant(fakeHttp, keys, settings, scope, io)
        val backupManager = BackupManager(offline, playlists, history, CloudBackupClient(fakeHttp, fakeGet), { settings.cloudBackupUrl to keys.backupCode }, scope, io)
        return AppContainer(keys, controller, LockGate(), reporter, settings, offline, playlists, history, assistant, null, backupManager)
    }

    /** Writes an old-format library.json entry plus its app-private audio file. */
    fun writeLegacyLibrary(dir: File, id: String = "legacy1"): File {
        dir.mkdirs()
        val audio = File(dir, "legacy_" + id + ".mp3").apply { writeBytes(ByteArray(2048) { it.toByte() }) }
        File(dir, "library.json").writeText(
            """[{"id":"$id","title":"Legacy Song","artist":"Old Source","artworkUrl":"","durationSec":45,"localPath":"${audio.absolutePath}"}]""",
        )
        return audio
    }
}
