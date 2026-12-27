package com.angel.chileprecio

import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.data.PurchaseSummaryCalculator
import com.angel.chileprecio.data.RatesSnapshot
import com.angel.chileprecio.logic.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PurchaseSummaryTest {

    private val zone = ZoneId.of("America/Argentina/Buenos_Aires")
    private val rates = RatesSnapshot(
        usdClp = 1017.05,
        usdOficial = 1655.0,
        usdTarjeta = 2151.5,
        usdMepMercado = 1928.8,
        fetchedAt = 1_700_000_000_000L,
        source = "DolarHoy",
        sourceDetail = "test",
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDate.of(year, month, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun day(year: Int, month: Int, day: Int): Long = LocalDate.of(year, month, day).toEpochDay()

    private fun log(
        id: Long,
        createdAt: Long,
        purchased: Boolean,
        clp: Double? = null,
        currency: Currency = Currency.CLP,
        amount: Double = clp ?: 0.0,
        clpTarjeta: Double? = null,
    ): PriceLog = PriceLog(
        id = id,
        createdAt = createdAt,
        source = LogSource.MANUAL,
        purchased = purchased,
        inputCurrency = currency,
        inputAmount = amount,
        clp = clp,
        usd = null,
        arsTarjeta = null,
        arsOficial = null,
        arsMep = null,
        clpTarjeta = clpTarjeta,
        clpOficial = null,
        clpMep = null,
        usdTarjeta = null,
        usdOficial = null,
        usdMep = null,
        rateUsdClp = 1017.05,
        rateOficial = 1655.0,
        rateTarjeta = 2151.5,
        rateMep = 1928.8,
        mepSource = "Mercado · DolarHoy",
        ratesFetchedAt = 1_700_000_000_000L,
        ratesSource = "DolarHoy",
        barcodeRaw = null,
        barcodeFormat = null,
        lat = null,
        lng = null,
        accuracy = null,
        locationTime = null,
        placeName = null,
        placeAddress = null,
        geocodedAt = null,
        locationStatus = LocationStatus.NO_PERMISSION,
    )

    private val logs = listOf(
        log(1, at(2027, 1, 10, 10), purchased = true, clp = 10_000.0),
        log(2, at(2027, 1, 12, 15), purchased = false, clp = 50_000.0),
        log(3, at(2027, 1, 15, 23, 30), purchased = true, clp = 20_000.0, currency = Currency.USD, amount = 19.66),
        log(4, at(2027, 1, 20, 12), purchased = true, clp = 5_000.0),
    )

    @Test
    fun `suma solo las compras tildadas dentro del periodo del viaje`() {
        val summary = PurchaseSummaryCalculator.summarize(
            logs,
            startDay = day(2027, 1, 10),
            endDay = day(2027, 1, 15),
            rates = rates,
            zone = zone,
        )
        assertEquals(2, summary.count)
        assertEquals(30_000.0, summary.totalClp, 0.001)
        assertEquals(listOf(1L, 3L), summary.logs.map { it.id })

        val usd = 30_000.0 / 1017.05
        assertEquals(usd, summary.totalUsd, 1e-9)
        assertEquals(usd * 2151.5, summary.totalArsTarjeta, 1e-6)
        assertEquals(usd * 1928.8, summary.totalArsMep, 1e-6)
        assertEquals(usd * 1655.0, summary.totalArsOficial, 1e-6)
    }

    @Test
    fun `la suma temporal a demanda no modifica el resumen del viaje`() {
        val tripSummary = PurchaseSummaryCalculator.summarize(
            logs, day(2027, 1, 10), day(2027, 1, 15), rates, zone,
        )
        val tempSummary = PurchaseSummaryCalculator.summarize(
            logs, day(2027, 1, 12), day(2027, 1, 20), rates, zone,
        )
        assertEquals(2, tempSummary.count)
        assertEquals(25_000.0, tempSummary.totalClp, 0.001)
        assertEquals(listOf(3L, 4L), tempSummary.logs.map { it.id })
        // El resumen final del viaje sigue siendo el mismo.
        assertEquals(30_000.0, tripSummary.totalClp, 0.001)
        assertEquals(2, tripSummary.count)
        assertEquals(30_000.0, PurchaseSummaryCalculator.summarize(logs, day(2027, 1, 10), day(2027, 1, 15), rates, zone).totalClp, 0.001)
        // En la consulta temporal aparecen también las consultas no tildadas del período (informativo).
        assertEquals(3, PurchaseSummaryCalculator.logsInRange(logs, day(2027, 1, 12), day(2027, 1, 20), zone).size)
    }

    @Test
    fun `sin fechas de viaje suma todas las compras tildadas`() {
        val summary = PurchaseSummaryCalculator.summarize(logs, null, null, rates, zone)
        assertEquals(3, summary.count)
        assertEquals(35_000.0, summary.totalClp, 0.001)
    }

    @Test
    fun `detecta compras fuera del periodo y toma el equivalente en CLP de consultas en ARS`() {
        val withArs = logs + log(
            5, at(2027, 1, 14, 9), purchased = true, currency = Currency.ARS, amount = 20_000.0, clpTarjeta = 12_000.0,
        )
        val start = day(2027, 1, 10)
        val end = day(2027, 1, 15)
        val summary = PurchaseSummaryCalculator.summarize(withArs, start, end, rates, zone)
        assertEquals(3, summary.count)
        assertEquals(42_000.0, summary.totalClp, 0.001)
        assertEquals(12_000.0, PurchaseSummaryCalculator.priceInClp(withArs.last()), 0.001)
        val outside = withArs.count { it.purchased && !PurchaseSummaryCalculator.inRange(it, start, end, zone) }
        assertEquals(1, outside)
    }

    @Test
    fun `los limites del periodo son inclusivos por dia calendario local`() {
        val start = day(2027, 1, 10)
        val end = day(2027, 1, 15)
        assertTrue(PurchaseSummaryCalculator.inRange(logs[0], start, end, zone))
        assertTrue(PurchaseSummaryCalculator.inRange(logs[2], start, end, zone)) // 15/01 23:30
        assertFalse(PurchaseSummaryCalculator.inRange(logs[3], start, end, zone)) // 20/01
        assertFalse(PurchaseSummaryCalculator.inRange(log(99, at(2027, 1, 16, 0, 10), true, 1.0), start, end, zone))
    }
}
