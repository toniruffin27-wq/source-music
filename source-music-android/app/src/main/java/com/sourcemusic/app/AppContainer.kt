package com.sourcemusic.app

import android.content.Context
import com.sourcemusic.app.data.JamendoApiClient
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.data.OkHttpGetter
import com.sourcemusic.app.data.SoundCloudApiClient
import com.sourcemusic.app.data.YouTubeDataApiClient
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.offline.Downloader
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.playback.ExoPlaybackEngine
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.settings.ApiKeyStore
import com.sourcemusic.app.settings.EncryptedApiKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class AppContainer(
    val keys: ApiKeyStore,
    val controller: MusicController,
    val lockGate: LockGate,
) {
    /** Build-time default keys (CI injects them from repository secrets; blank in source control). */
    data class DefaultKeys(val youTube: String = "", val jamendo: String = "")

    companion object {
        /** A key Kate enters in API Keys & Settings always wins over the build-time default. */
        fun catalogs(
            http: com.sourcemusic.app.data.HttpGetter,
            keys: ApiKeyStore,
            defaults: DefaultKeys = DefaultKeys(),
        ): Map<MusicSource, MusicCatalog> = mapOf(
            MusicSource.YOUTUBE to YouTubeDataApiClient(http) { keys.youTubeApiKey.ifBlank { defaults.youTube } },
            MusicSource.SOUNDCLOUD to SoundCloudApiClient(http) { keys.soundCloudToken },
            MusicSource.JAMENDO to JamendoApiClient(http) { keys.jamendoClientId.ifBlank { defaults.jamendo } },
        )

        fun build(
            context: Context,
            keys: ApiKeyStore,
            engine: PlaybackEngine,
            defaults: DefaultKeys = DefaultKeys(),
            scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ): AppContainer {
            val http = OkHttpGetter()
            val app = context.applicationContext
            val downloader = Downloader { url, dest ->
                val prefix = "asset:///"
                if (url.startsWith(prefix)) {
                    app.assets.open(url.removePrefix(prefix)).use { input -> dest.outputStream().use { input.copyTo(it) } }
                } else {
                    http.download(url, dest)
                }
            }
            val offline = OfflineLibrary(File(app.filesDir, "offline"), downloader)
            val controller = MusicController(catalogs(http, keys, defaults), engine, offline, scope)
            return AppContainer(keys, controller, LockGate())
        }

        fun production(context: Context): AppContainer =
            build(
                context, EncryptedApiKeyStore.create(context), ExoPlaybackEngine(context),
                DefaultKeys(BuildConfig.DEFAULT_YOUTUBE_API_KEY, BuildConfig.DEFAULT_JAMENDO_CLIENT_ID),
            )
    }
}
