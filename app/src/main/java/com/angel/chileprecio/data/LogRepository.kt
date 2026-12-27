package com.angel.chileprecio.data

import android.content.Context
import com.angel.chileprecio.ChilePrecioApp
import com.angel.chileprecio.location.GeocodeHelper
import com.angel.chileprecio.location.GeocodeResult
import com.angel.chileprecio.location.GeocodeScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class GeocodeRunResult(
    val processed: Int,
    val resolved: Int,
    val stillPending: Int,
    val retryableFailures: Int,
)

/**
 * Registro de consultas: guarda cada precio consultado (manual o escaneado) con su ubicación,
 * mantiene la planilla CSV en Descargas y resuelve los nombres de lugar cuando hay internet.
 */
class LogRepository(context: Context) {

    private val app = context.applicationContext
    private val db = LogDb(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val exportMutex = Mutex()
    private val geocodeMutex = Mutex()

    private val _logs = MutableStateFlow<List<PriceLog>>(emptyList())
    val logs: StateFlow<List<PriceLog>> = _logs.asStateFlow()

    init {
        _logs.value = db.getAll()
        autoExport()
    }

    fun add(log: PriceLog): Long {
        val id = db.insert(log)
        reloadAndAutoExport()
        if (log.locationStatus == LocationStatus.PENDING && log.hasCoordinates) {
            GeocodeScheduler.schedule(app)
        }
        return id
    }

    fun delete(id: Long) {
        db.delete(id)
        reloadAndAutoExport()
    }

    fun setPurchased(id: Long, purchased: Boolean) {
        db.updatePurchased(id, purchased)
        reloadAndAutoExport()
    }

    fun clear() {
        db.clear()
        reloadAndAutoExport()
    }

    fun refresh() {
        _logs.value = db.getAll()
    }

    private fun reloadAndAutoExport() {
        _logs.value = db.getAll()
        autoExport()
    }

    private fun autoExport() {
        scope.launch {
            exportMutex.withLock {
                CsvExporter.writeToDownloads(app, _logs.value)
            }
        }
    }

    /**
     * Geocodifica las consultas que tienen coordenadas pero aún no tienen lugar.
     * Se llama en primer plano cuando hay red y desde GeocodeWorker cuando aparece Wi-Fi.
     */
    suspend fun resolvePendingGeocodes(limit: Int = 50): GeocodeRunResult = withContext(Dispatchers.IO) {
        geocodeMutex.withLock {
            val pending = db.pendingGeocode(limit)
            if (pending.isEmpty()) {
                return@withLock GeocodeRunResult(0, 0, 0, 0)
            }
            var processed = 0
            var resolved = 0
            var failures = 0
            for (log in pending) {
                val lat = log.lat ?: continue
                val lng = log.lng ?: continue
                processed++
                try {
                    when (val result = GeocodeHelper.reverse(app, lat, lng)) {
                        is GeocodeResult.Found -> {
                            db.updateGeocode(
                                log.id,
                                LocationStatus.RESOLVED,
                                result.placeName,
                                result.address,
                                System.currentTimeMillis(),
                            )
                            resolved++
                        }

                        GeocodeResult.NotFound -> {
                            db.updateGeocode(log.id, LocationStatus.NOT_FOUND, null, null, System.currentTimeMillis())
                        }

                        GeocodeResult.Retry -> failures++
                    }
                } catch (t: Throwable) {
                    failures++
                }
            }
            _logs.value = db.getAll()
            exportMutex.withLock {
                CsvExporter.writeToDownloads(app, _logs.value)
            }
            GeocodeRunResult(
                processed = processed,
                resolved = resolved,
                stillPending = db.countPendingGeocode(),
                retryableFailures = failures,
            )
        }
    }
}
