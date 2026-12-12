package com.sourcemusic.app

import android.app.Application
import com.sourcemusic.app.crash.CrashReporting

class SourceMusicApplication : Application() {
    /** Lazily built so instrumentation/Robolectric tests can supply their own graph without touching the Keystore. */
    val container: AppContainer by lazy { AppContainer.production(this) }

    override fun onCreate() {
        super.onCreate()
        CrashReporting.init(this, BuildConfig.SENTRY_DSN)
    }
}
