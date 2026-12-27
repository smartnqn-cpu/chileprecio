package com.angel.chileprecio.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.angel.chileprecio.ChilePrecioApp
import com.angel.chileprecio.location.GeocodeScheduler
import java.util.concurrent.TimeUnit

/**
 * Programa las actualizaciones automáticas:
 *  - periódica cada 15 minutos, solo con Wi-Fi (NetworkType.UNMETERED);
 *  - inmediata apenas haya Wi-Fi (al abrir la app, al reiniciar el teléfono o al programar el trabajo).
 * Al completarse con éxito, WorkManager vuelve a dejar todo listo para el próximo Wi-Fi.
 */
object UpdateScheduler {
    private const val PERIODIC_WORK = "rates_periodic_wifi"
    private const val ONESHOT_WORK = "rates_oneshot_wifi"

    private fun wifiConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .build()

    fun ensureScheduled(context: Context) {
        val app = context.applicationContext
        val wm = WorkManager.getInstance(app)

        val periodic = PeriodicWorkRequestBuilder<RatesWorker>(15, TimeUnit.MINUTES, 5, TimeUnit.MINUTES)
            .setConstraints(wifiConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, periodic)

        val oneshot = OneTimeWorkRequestBuilder<RatesWorker>()
            .setConstraints(wifiConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(ONESHOT_WORK, ExistingWorkPolicy.KEEP, oneshot)

        GeocodeScheduler.schedule(app)
    }
}

/**
 * Descarga las cotizaciones cuando el sistema detecta una red Wi-Fi disponible.
 */
class RatesWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ChilePrecioApp ?: return Result.failure()
        val ok = app.ratesRepository.refresh(force = false)
        return if (ok) Result.success() else Result.retry()
    }
}
