package com.sourcemusic.app

import android.content.Context
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.data.OkHttpGetter
import com.sourcemusic.app.data.YouTubeDataApiClient
import com.sourcemusic.app.issue.EcoIssueOutbox
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.issue.FileIssueOutboxStore
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.lock.PrefsLockStateStore
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.player.PlaybackSession
import com.sourcemusic.app.playback.AndroidPlaybackSession
import com.sourcemusic.app.playback.ExoPlaybackEngine
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.settings.ApiKeyStore
import com.sourcemusic.app.settings.EncryptedApiKeyStore
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.settings.PlaybackSettings
import com.sourcemusic.app.settings.PrefsPlaybackSettings
import com.sourcemusic.app.settings.SharedTokenSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class AppContainer(
    val keys: ApiKeyStore,
    val controller: MusicController,
    val lockGate: LockGate,
    val issueReporter: EcoIssueReporter? = null,
    val settings: PlaybackSettings = InMemoryPlaybackSettings(),
) {
    /** Build-time default keys (CI injects them from repository secrets; blank in source control). */
    data class DefaultKeys(val youTube: String = "")

    companion object {
        const val ISSUE_NOTIFICATION_ID = 7302

        /** A key entered in Settings always wins over the build-time default. */
        fun catalogs(
            http: com.sourcemusic.app.data.HttpGetter,
            keys: ApiKeyStore,
            defaults: DefaultKeys = DefaultKeys(),
        ): Map<MusicSource, MusicCatalog> = mapOf(
            MusicSource.YOUTUBE to YouTubeDataApiClient(http) { keys.youTubeApiKey.ifBlank { defaults.youTube } },
        )

        fun build(
            context: Context,
            keys: ApiKeyStore,
            engine: PlaybackEngine,
            defaults: DefaultKeys = DefaultKeys(),
            scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            lockGate: LockGate? = null,
            session: PlaybackSession? = null,
            reporter: EcoIssueReporter? = null,
            settings: PlaybackSettings = InMemoryPlaybackSettings(),
        ): AppContainer {
            val http = OkHttpGetter()
            val app = context.applicationContext
            val offline = OfflineLibrary(File(app.filesDir, "offline"))
            val issueReporter = reporter ?: EcoIssueReporter(
                outbox = EcoIssueOutbox(FileIssueOutboxStore(File(app.filesDir, "ecosystem/issues.json"))),
                pat = { keys.githubPat.trim().ifEmpty { SharedTokenSync.githubPat(app) } },
                post = { url, headers, body -> http.postJson(url, headers, body) },
                onWarning = {
                    EcoNotify.issue(
                        app,
                        ISSUE_NOTIFICATION_ID,
                        "Source Music issue queued",
                        "A problem was saved on this device. It will be sent when GitHub is available.",
                    )
                },
                appVersion = BuildConfig.VERSION_NAME,
                scope = scope,
            )
            val controller = MusicController(
                catalogs(http, keys, defaults),
                engine,
                offline,
                scope,
                session = session,
                reporter = issueReporter,
                settings = settings,
            )
            return AppContainer(keys, controller, lockGate ?: LockGate(), issueReporter, settings)
        }

        fun production(context: Context): AppContainer {
            val app = context.applicationContext
            return build(
                context = app,
                keys = EncryptedApiKeyStore.create(app),
                engine = ExoPlaybackEngine(app),
                defaults = DefaultKeys(BuildConfig.DEFAULT_YOUTUBE_API_KEY),
                lockGate = LockGate(store = PrefsLockStateStore(app)),
                session = AndroidPlaybackSession(app),
                settings = PrefsPlaybackSettings(app),
            )
        }
    }
}
