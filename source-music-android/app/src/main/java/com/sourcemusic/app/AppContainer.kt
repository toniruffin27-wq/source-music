package com.sourcemusic.app

import android.content.Context
import androidx.work.WorkManager
import com.sourcemusic.app.auth.AuthManager
import com.sourcemusic.app.auth.EncryptedTokenStore
import com.sourcemusic.app.auth.HttpTokenEndpoint
import com.sourcemusic.app.config.AppConfig
import com.sourcemusic.app.data.MetadataCache
import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.local.AppDatabase
import com.sourcemusic.app.data.remote.RemoteSevenDigitalRepository
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import com.sourcemusic.app.entitlement.EntitlementGate
import com.sourcemusic.app.offline.DrmLicenseCache
import com.sourcemusic.app.offline.LicenseRenewalScheduler
import com.sourcemusic.app.offline.Media3SegmentStore
import com.sourcemusic.app.offline.MediaDrmLicenseCache
import com.sourcemusic.app.offline.OfflineManager
import com.sourcemusic.app.offline.OwnedFileStore
import com.sourcemusic.app.offline.PrivateOwnedFileStore
import com.sourcemusic.app.offline.RenewalScheduling
import com.sourcemusic.app.offline.SandboxLicenseCache
import com.sourcemusic.app.offline.SandboxOwnedFileStore
import com.sourcemusic.app.offline.SandboxSegmentStore
import com.sourcemusic.app.offline.SegmentStore
import com.sourcemusic.app.playback.ExoPlaybackEngine
import com.sourcemusic.app.playback.PlaybackEngine
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Manual dependency graph. Production uses the live 7digital client unless the consumer key is blank. */
class AppContainer(
    val config: AppConfig,
    val repository: SevenDigitalRepository,
    val authManager: AuthManager?,
    val database: AppDatabase,
    val engine: PlaybackEngine,
    licenseCache: DrmLicenseCache,
    segmentStore: SegmentStore,
    ownedFileStore: OwnedFileStore,
    val renewalScheduler: RenewalScheduling,
) {
    val gate = EntitlementGate(repository)
    val metadata = MetadataCache(repository, database.metadataDao())
    val offline = OfflineManager(repository, gate, database.offlineDao(), licenseCache, segmentStore, ownedFileStore, renewalScheduler)

    companion object {
        fun production(context: Context): AppContainer {
            val app = context.applicationContext
            val config = AppConfig.fromBuildConfig()
            val db = AppDatabase.create(app)
            val scheduler = LicenseRenewalScheduler { WorkManager.getInstance(app) }
            if (config.useSandboxPreview) {
                return AppContainer(
                    config, SandboxPreviewRepository(), null, db, ExoPlaybackEngine(app),
                    SandboxLicenseCache(), SandboxSegmentStore(app), SandboxOwnedFileStore(app), scheduler,
                )
            }
            val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
            val auth = AuthManager(
                authorizeEndpoint = config.authorizeEndpoint,
                clientId = config.consumerKey,
                redirectUri = config.redirectUri,
                tokenStore = EncryptedTokenStore(app),
                tokenEndpoint = HttpTokenEndpoint(http, config.tokenEndpoint, config.consumerKey),
            )
            return AppContainer(
                config, RemoteSevenDigitalRepository(config, http, auth), auth, db, ExoPlaybackEngine(app),
                MediaDrmLicenseCache(), Media3SegmentStore(app), PrivateOwnedFileStore(app, http), scheduler,
            )
        }

        /** Sandbox Preview graph with an in-memory database, used by automated round-trip tests. */
        fun sandboxForTests(context: Context, engine: PlaybackEngine, scheduler: RenewalScheduling): AppContainer {
            val app = context.applicationContext
            return AppContainer(
                AppConfig.fromBuildConfig().copy(consumerKey = ""), SandboxPreviewRepository(), null,
                AppDatabase.create(app, inMemory = true), engine,
                SandboxLicenseCache(), SandboxSegmentStore(app), SandboxOwnedFileStore(app), scheduler,
            )
        }
    }
}
