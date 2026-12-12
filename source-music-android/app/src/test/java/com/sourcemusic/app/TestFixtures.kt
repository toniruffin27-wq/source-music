package com.sourcemusic.app

import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.offline.Downloader
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.io.IOException

object TestFixtures {
    val noNetwork = HttpGetter { _, _ -> throw IOException("network disabled in tests") }
    val fakeDownloader = Downloader { _, dest -> dest.writeBytes(ByteArray(2048) { it.toByte() }) }

    fun container(dir: File, engine: FakePlaybackEngine, scope: CoroutineScope, io: CoroutineDispatcher): AppContainer {
        val keys = InMemoryApiKeyStore()
        val controller = MusicController(AppContainer.catalogs(noNetwork, keys), engine, OfflineLibrary(dir, fakeDownloader), scope, io)
        return AppContainer(keys, controller, LockGate())
    }
}
