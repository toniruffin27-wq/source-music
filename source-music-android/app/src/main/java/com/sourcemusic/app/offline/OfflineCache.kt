package com.sourcemusic.app.offline

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Single SimpleCache over app-private filesDir/offline_drm. Segments arrive CENC-encrypted from the DRM manifest
 * and stay encrypted at rest; they are only decryptable with the cached offline license. Never exported.
 */
object OfflineCache {
    const val DIR_NAME = "offline_drm"
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var db: StandaloneDatabaseProvider? = null

    fun dir(context: Context): File = File(context.applicationContext.filesDir, DIR_NAME)

    fun databaseProvider(context: Context): StandaloneDatabaseProvider = db ?: synchronized(this) {
        db ?: StandaloneDatabaseProvider(context.applicationContext).also { db = it }
    }

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(dir(context), NoOpCacheEvictor(), databaseProvider(context)).also { cache = it }
    }
}
