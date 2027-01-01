package net.akazakov.unitcast.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import net.akazakov.unitcast.rates.RefreshResult
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset

/** With the rates of today on the device, a run does nothing, so new ones may be looked for often. */
private val INTERVAL = Duration.ofHours(3)

/** Downloads new exchange rates while the app is closed. */
class RatesWorker(context: Context, parameters: WorkerParameters, private val rates: Rates) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = when (rates.refresh(LocalDate.now(ZoneOffset.UTC))) {
        RefreshResult.Fresh, RefreshResult.Updated -> Result.success()
        RefreshResult.Offline -> Result.retry()
    }

    /** Gives the worker the [rates] of the application, because only one store may write the file. */
    class Factory(private val rates: Rates) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? = if (workerClassName == RatesWorker::class.java.name) {
            RatesWorker(appContext, workerParameters, rates)
        } else {
            null
        }
    }

    companion object {
        internal const val NAME = "rates"

        /** Changes nothing if the work is already scheduled. It opens a database, so call it off the main thread. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RatesWorker>(INTERVAL)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
