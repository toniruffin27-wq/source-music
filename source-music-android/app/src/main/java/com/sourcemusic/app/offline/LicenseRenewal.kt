package com.sourcemusic.app.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sourcemusic.app.SourceMusicApplication
import java.util.concurrent.TimeUnit

interface RenewalScheduling {
    fun ensureScheduled()
}

/** Renews offline DRM licenses every 30 days via WorkManager PeriodicWorkRequest. */
class LicenseRenewalScheduler(private val workManager: () -> WorkManager) : RenewalScheduling {
    override fun ensureScheduled() {
        workManager().enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, buildRequest())
    }

    companion object {
        const val UNIQUE_NAME = "offline-license-renewal"
        const val INTERVAL_DAYS = 30L

        fun buildRequest(): PeriodicWorkRequest =
            PeriodicWorkRequestBuilder<LicenseRenewalWorker>(INTERVAL_DAYS, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(UNIQUE_NAME)
                .build()
    }
}

class LicenseRenewalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? SourceMusicApplication ?: return Result.failure()
        return try {
            app.container.offline.renewAllLicenses()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}

class NoOpRenewalScheduler : RenewalScheduling {
    var calls = 0
        private set
    override fun ensureScheduled() { calls++ }
}
