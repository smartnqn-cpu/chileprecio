package com.angel.chileprecio

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.data.PurchasePdfExporter
import com.angel.chileprecio.data.PurchaseReport
import com.angel.chileprecio.data.PurchaseSummaryCalculator
import com.angel.chileprecio.data.RatesSnapshot
import com.angel.chileprecio.data.TripDates
import com.angel.chileprecio.logic.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Verifica en un dispositivo real que el PDF de resumen sea A4 vertical y de varias páginas. */
@RunWith(AndroidJUnit4::class)
class PurchasePdfInstrumentedTest {

    @Test
    fun generaPdfA4VerticalConResumenTemporalYVariasPaginas() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val zone = ZoneId.systemDefault()
        val rates = RatesSnapshot(
            usdClp = 1017.05, usdOficial = 1655.0, usdTarjeta = 2151.5,
            usdMepMercado = 1928.8, fetchedAt = 1_798_370_000_000L,
            source = "DolarHoy", sourceDetail = "prueba",
        )
        val startMs = LocalDate.of(2027, 1, 10).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val logs = (1..46).map { i ->
            val clp = 1_000.0 + i * 137.0
            PriceLog(
                id = i.toLong(),
                createdAt = startMs + i * 3_600_000L,
                source = if (i % 3 == 0) LogSource.SCAN_QR else LogSource.MANUAL,
                purchased = i % 2 == 0,
                inputCurrency = Currency.CLP,
                inputAmount = clp,
                clp = clp,
                usd = null, arsTarjeta = null, arsOficial = null, arsMep = null,
                clpTarjeta = null, clpOficial = null, clpMep = null,
                usdTarjeta = null, usdOficial = null, usdMep = null,
                rateUsdClp = 1017.05, rateOficial = 1655.0, rateTarjeta = 2151.5, rateMep = 1928.8,
                mepSource = "Santander (manual)", ratesFetchedAt = 1_798_370_000_000L, ratesSource = "DolarHoy",
                barcodeRaw = if (i % 3 == 0) "780123456789$i" else null,
                barcodeFormat = if (i % 3 == 0) "EAN-13" else null,
                lat = null, lng = null, accuracy = null, locationTime = null,
                placeName = "Local de prueba número $i, Providencia, Santiago",
                placeAddress = "Av. Providencia 1234, Providencia, Chile",
                geocodedAt = 1_798_370_000_000L,
                locationStatus = LocationStatus.RESOLVED,
            )
        }
        val startDay = LocalDate.of(2027, 1, 10).toEpochDay()
        val endDay = LocalDate.of(2027, 1, 22).toEpochDay()
        val summary = PurchaseSummaryCalculator.summarize(logs, startDay, endDay, rates, zone)
        val tempSummary = PurchaseSummaryCalculator.summarize(logs, startDay, startDay + 2, rates, zone)
        val report = PurchaseReport(
            generatedAt = System.currentTimeMillis(),
            trip = TripDates(startDay, endDay),
            summary = summary,
            totalLogs = logs.size,
            purchasedOutsideTrip = 0,
            temporaryStartDay = startDay,
            temporaryEndDay = startDay + 2,
            temporarySummary = tempSummary,
            temporaryLogsInRange = PurchaseSummaryCalculator.logsInRange(logs, startDay, startDay + 2, zone).size,
            rates = rates,
        )

        val file = PurchasePdfExporter.generate(context, report)
        try {
            assertTrue("El PDF debería pesar algunos KB", file.length() > 4_000)
            val header = file.inputStream().use { input -> ByteArray(5).also { input.read(it) } }
            assertEquals("%PDF-", String(header))

            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertTrue("Debe haber varias páginas (${renderer.pageCount})", renderer.pageCount >= 2)
                    for (i in 0 until renderer.pageCount) {
                        val page = renderer.openPage(i)
                        try {
                            assertEquals(595, page.width)
                            assertEquals(842, page.height)
                            assertTrue("La página $i debe ser vertical", page.width < page.height)
                        } finally {
                            page.close()
                        }
                    }
                }
            }
        } finally {
            file.delete()
        }
    }
}
