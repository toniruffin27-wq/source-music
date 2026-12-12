package com.sourcemusic.app

import android.app.Application
import com.sourcemusic.app.crash.CrashReporting

class SourceMusicApplication : Application() {
    /** Tests may replace this before the activity starts. */
    var containerOverride: AppContainer? = null
    val container: AppContainer by lazy { containerOverride ?: AppContainer.production(this) }

    override fun onCreate() {
        super.onCreate()
        CrashReporting.init(this, BuildConfig.SENTRY_DSN)
    }
}
