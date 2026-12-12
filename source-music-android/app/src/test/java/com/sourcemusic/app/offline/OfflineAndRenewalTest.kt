package com.sourcemusic.app.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.sourcemusic.app.data.local.AppDatabase
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import com.sourcemusic.app.entitlement.EntitlementGate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class OfflineAndRenewalTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.create(context, inMemory = true)
    }

    @After
    fun tearDown() = db.close()

    private fun manager(repo: SandboxPreviewRepository, scheduler: RenewalScheduling, now: Long = 1_000L) = OfflineManager(
        repo, EntitlementGate(repo), db.offlineDao(), SandboxLicenseCache(), SandboxSegmentStore(context),
        SandboxOwnedFileStore(context), scheduler, clock = { now },
    )

    @Test
    fun renewalRequestIsPeriodicEvery30Days() {
        val request = LicenseRenewalScheduler.buildRequest()
        assertEquals(TimeUnit.DAYS.toMillis(30), request.workSpec.intervalDuration)
        assertTrue(request.workSpec.isPeriodic)
        assertTrue(request.tags.contains(LicenseRenewalScheduler.UNIQUE_NAME))
    }

    @Test
    fun schedulerEnqueuesUniquePeriodicWork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        val wm = WorkManager.getInstance(context)
        val scheduler = LicenseRenewalScheduler { wm }
        scheduler.ensureScheduled()
        scheduler.ensureScheduled() // KEEP policy: still one
        val infos = wm.getWorkInfosForUniqueWork(LicenseRenewalScheduler.UNIQUE_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos[0].state)
    }

    @Test
    fun saveForOfflineStoresLicenseAndSchedulesRenewal() = runBlocking {
        val repo = SandboxPreviewRepository(SubscriptionStatus.ACTIVE)
        val scheduler = NoOpRenewalScheduler()
        val track = repo.trackById("sandbox-track-8")!!
        val result = manager(repo, scheduler).saveForOffline(track)
        assertEquals(SaveResult.Saved("sandbox-track-8"), result)
        val saved = db.offlineDao().byId("sandbox-track-8")!!
        assertEquals(1_000L + 30L * OfflineManager.DAY_MS, saved.licenseExpiresAtEpochMs)
        assertTrue(saved.keySetIdBase64 != null)
        assertTrue(saved.localPath.startsWith(context.filesDir.absolutePath))
        assertEquals(1, scheduler.calls)
    }

    @Test
    fun saveForOfflineDeniedWhenLapsed() = runBlocking {
        val repo = SandboxPreviewRepository(SubscriptionStatus.LAPSED)
        val scheduler = NoOpRenewalScheduler()
        val result = manager(repo, scheduler).saveForOffline(repo.trackById("sandbox-track-1")!!)
        assertTrue(result is SaveResult.Denied)
        assertEquals(0, db.offlineDao().all().size)
        assertEquals(0, scheduler.calls)
    }

    @Test
    fun renewalExtendsLicensesOnlyWhileSubscribed() = runBlocking {
        val repo = SandboxPreviewRepository(SubscriptionStatus.ACTIVE)
        manager(repo, NoOpRenewalScheduler(), now = 0L).saveForOffline(repo.trackById("sandbox-track-2")!!)
        val later = manager(repo, NoOpRenewalScheduler(), now = 29L * OfflineManager.DAY_MS)
        assertEquals(1, later.renewAllLicenses())
        assertEquals(59L * OfflineManager.DAY_MS, db.offlineDao().byId("sandbox-track-2")!!.licenseExpiresAtEpochMs)
        repo.subscriptionStatus = SubscriptionStatus.LAPSED
        assertEquals(0, later.renewAllLicenses())
    }
}
