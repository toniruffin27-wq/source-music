package com.sourcemusic.app

import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.offline.OfflineLibrary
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
    ): AppContainer {
        val keys = InMemoryApiKeyStore()
        val controller = MusicController(
            catalogs(catalog), engine, OfflineLibrary(dir), scope, io,
            session = null, reporter = reporter, settings = settings,
        )
        return AppContainer(keys, controller, LockGate(), reporter, settings)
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
