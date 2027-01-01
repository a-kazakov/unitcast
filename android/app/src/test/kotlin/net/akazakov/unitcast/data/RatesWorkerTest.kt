package net.akazakov.unitcast.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.test.runTest
import net.akazakov.unitcast.rates.RefreshResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RatesWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `without an answer from a source the worker tries again later`() = runTest {
        val expected = mapOf(
            RefreshResult.Updated to Result.success(),
            RefreshResult.Fresh to Result.success(),
            RefreshResult.Offline to Result.retry(),
        )
        expected.forEach { (refreshed, result) ->
            val worker = TestListenableWorkerBuilder<RatesWorker>(context)
                .setWorkerFactory(RatesWorker.Factory(FakeRates(refreshed)))
                .build()
            assertEquals(result, worker.doWork())
        }
    }

    @Test
    fun `the work is scheduled once, for when there is a network`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        fun scheduled() = WorkManager.getInstance(context).getWorkInfosForUniqueWork(RatesWorker.NAME).get().single()
        RatesWorker.schedule(context)
        val first = scheduled()
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)
        RatesWorker.schedule(context)
        assertEquals(first.id, scheduled().id)
    }
}
