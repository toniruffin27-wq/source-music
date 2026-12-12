package com.sourcemusic.app.crash

import android.content.Context
import io.sentry.android.core.SentryAndroid

/** Crash reporting only - no analytics, no ads. Inert unless a Sentry DSN is configured at build time. */
object CrashReporting {
    var enabled: Boolean = false
        private set

    fun init(context: Context, dsn: String) {
        if (dsn.isBlank()) return
        SentryAndroid.init(context) { options ->
            options.dsn = dsn
            options.isSendDefaultPii = false
            options.tracesSampleRate = 0.0
        }
        enabled = true
    }
}
