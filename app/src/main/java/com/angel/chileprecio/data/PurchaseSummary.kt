package com.angel.chileprecio.data

import java.time.Instant
import java.time.ZoneId

/** Resumen de compras tildadas dentro de un período (o de todo el registro si no hay fechas). */
data class PurchaseSummary(
    val count: Int,
    val totalClp: Double,
    val totalUsd: Double,
    val totalArsTarjeta: Double,
    val totalArsMep: Double,
    val totalArsOficial: Double,
    /** Consultas tildadas incluidas, ordenadas por fecha. */
    val logs: List<PriceLog>,
)

/**
 * Cálculos puros de sumatorias de compras. No modifica el registro: solo filtra y suma.
 * El período se compara por día calendario local del dispositivo, con inicio y fin inclusivos.
 */
object PurchaseSummaryCalculator {

    /** Monto en pesos chilenos de una consulta: CLP directo, o el equivalente si se ingresó USD/ARS. */
    fun priceInClp(log: PriceLog): Double = log.clp ?: log.clpTarjeta ?: 0.0

    fun dayOf(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().toEpochDay()

    fun inRange(log: PriceLog, startDay: Long?, endDay: Long?, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (startDay == null || endDay == null) return true
        val day = dayOf(log.createdAt, zone)
        return day in startDay..endDay
    }

    fun logsInRange(logs: List<PriceLog>, startDay: Long?, endDay: Long?, zone: ZoneId = ZoneId.systemDefault()): List<PriceLog> =
        logs.filter { inRange(it, startDay, endDay, zone) }

    fun summarize(
        logs: List<PriceLog>,
        startDay: Long?,
        endDay: Long?,
        rates: RatesSnapshot,
        zone: ZoneId = ZoneId.systemDefault(),
    ): PurchaseSummary {
        val selected = logs.filter { it.purchased && inRange(it, startDay, endDay, zone) }
            .sortedBy { it.createdAt }
        val totalClp = selected.sumOf { priceInClp(it) }
        val usd = if (rates.usdClp > 0.0) totalClp / rates.usdClp else 0.0
        return PurchaseSummary(
            count = selected.size,
            totalClp = totalClp,
            totalUsd = usd,
            totalArsTarjeta = usd * rates.usdTarjeta,
            totalArsMep = usd * rates.usdMep,
            totalArsOficial = usd * rates.usdOficial,
            logs = selected,
        )
    }
}

/** Rango de fechas del viaje en días epoch (LocalDate.toEpochDay()). null = sin fechas definidas. */
data class TripDates(val startDay: Long?, val endDay: Long?) {
    val isSet: Boolean get() = startDay != null && endDay != null
}

/** Persistencia de las fechas de inicio y fin del viaje. */
class TripPreferences(context: android.content.Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)

    fun load(): TripDates {
        val start = prefs.getLong(KEY_START, NO_VALUE).takeIf { it != NO_VALUE }
        val end = prefs.getLong(KEY_END, NO_VALUE).takeIf { it != NO_VALUE }
        return if (start != null && end != null && start <= end) TripDates(start, end) else TripDates(null, null)
    }

    fun save(startDay: Long, endDay: Long) {
        require(startDay <= endDay) { "La fecha de inicio no puede ser posterior a la de fin" }
        prefs.edit().putLong(KEY_START, startDay).putLong(KEY_END, endDay).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_START).remove(KEY_END).apply()
    }

    companion object {
        private const val PREFS = "trip_prefs"
        private const val KEY_START = "trip_start_day"
        private const val KEY_END = "trip_end_day"
        private const val NO_VALUE = Long.MIN_VALUE
    }
}
