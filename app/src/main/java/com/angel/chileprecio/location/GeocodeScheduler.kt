package com.angel.chileprecio.location

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.angel.chileprecio.ChilePrecioApp
import java.util.concurrent.TimeUnit

object GeocodeScheduler {
    private const val WORK_NAME = "geocode_pending_places"

    fun schedule(context: Context) {
        val app = context.applicationContext
        val request = OneTimeWorkRequestBuilder<GeocodeWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED) // prioriza Wi-Fi para no gastar datos
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }
}

/**
 * Resuelve nombres de lugar para las consultas pendientes cuando hay Wi-Fi.
 */
class GeocodeWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ChilePrecioApp ?: return Result.failure()
        val result = app.logRepository.resolvePendingGeocodes(limit = 200)
        return if (result.retryableFailures > 0 || result.stillPending > 0) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
