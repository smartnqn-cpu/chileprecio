package com.angel.chileprecio

import com.angel.chileprecio.data.CsvBuilder
import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.logic.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvBuilderTest {

    private val log = PriceLog(
        id = 7,
        createdAt = 1_798_370_460_000L,
        source = LogSource.SCAN_QR,
        purchased = true,
        inputCurrency = Currency.CLP,
        inputAmount = 10_000.0,
        clp = 10_000.0,
        usd = 9.832358,
        arsTarjeta = 21_154.31,
        arsOficial = 16_272.55,
        arsMep = 18_964.65,
        clpTarjeta = null,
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
        ratesFetchedAt = 1_798_370_000_000L,
        ratesSource = "DolarHoy",
        barcodeRaw = "https://pago.cl/?total=10000",
        barcodeFormat = "QR",
        lat = -33.4312,
        lng = -70.6123,
        accuracy = 12.6f,
        locationTime = 1_798_370_459_000L,
        placeName = "Costanera Center, Providencia",
        placeAddress = "Av. Andrés Bello 2425, Providencia, Chile",
        geocodedAt = 1_798_370_500_000L,
        locationStatus = LocationStatus.RESOLVED,
    )

    @Test
    fun `genera encabezado y fila con MEP ubicacion y enlace al mapa`() {
        val csv = CsvBuilder.build(listOf(log))
        val lines = csv.trimEnd('\r', '\n').split("\r\n")
        assertEquals(2, lines.size)

        val header = lines[0].split(";")
        assertEquals(34, CsvBuilder.HEADER.size)
        assertEquals(CsvBuilder.HEADER.size, header.size)
        assertTrue(lines[0].contains("\"Comprada\""))
        assertTrue(lines[0].contains("\"ARS con dolar MEP\""))
        assertTrue(lines[0].contains("\"Dolar MEP (ARS)\""))
        assertTrue(lines[0].contains("\"Fuente dolar MEP\""))
        assertTrue(lines[0].contains("\"Lugar\""))
        assertTrue(lines[0].contains("\"Enlace al mapa\""))

        val row = lines[1]
        assertTrue(row.contains("\"Escaneo QR\";\"Sí\";"))
        assertTrue(row.contains(";10000,00;"))
        assertTrue(row.contains(";21154,31;"))
        assertTrue(row.contains(";16272,55;"))
        assertTrue(row.contains(";18964,65;"))
        assertTrue(row.contains(";1928,80;"))
        assertTrue(row.contains("\"Mercado · DolarHoy\""))
        assertTrue(row.contains(";1017,05;"))
        assertTrue(row.contains(";-33,43120;"))
        assertTrue(row.contains(";-70,61230;"))
        assertTrue(row.contains("\"Costanera Center, Providencia\""))
        assertTrue(row.contains("\"Lugar identificado\""))
        assertTrue(row.contains("https://www.google.com/maps?q=-33.431200,-70.612300"))
    }

    @Test
    fun `neutraliza formulas en textos y deja vacios los datos opcionales`() {
        val manual = log.copy(
            id = 8,
            source = LogSource.MANUAL,
            purchased = false,
            barcodeRaw = "=HYPERLINK(\"http://malo\")",
            barcodeFormat = null,
            clp = null, usd = null, arsTarjeta = null, arsOficial = null, arsMep = null,
            clpTarjeta = 9_500.0, clpOficial = 7_000.0, clpMep = 8_200.0,
            usdTarjeta = 9.32, usdOficial = 12.08, usdMep = 10.37,
            rateMep = 1850.0, mepSource = "Santander (manual)",
            inputCurrency = Currency.ARS, inputAmount = 20_000.0,
            lat = null, lng = null, accuracy = null, placeName = null, placeAddress = null,
            geocodedAt = null, locationStatus = LocationStatus.NO_PERMISSION,
        )
        val row = CsvBuilder.build(listOf(manual)).split("\r\n")[1]
        assertTrue(row.contains("\"Manual\";\"No\";"))
        assertTrue(row.contains("\"'=HYPERLINK(\"\"http://malo\"\")\""))
        assertTrue(row.contains(";20000,00;"))
        assertTrue(row.contains(";9500,00;"))
        assertTrue(row.contains(";7000,00;"))
        assertTrue(row.contains(";8200,00;"))
        assertTrue(row.contains(";1850,00;"))
        assertTrue(row.contains("\"Santander (manual)\""))
        assertTrue(row.contains("\"Sin ubicación (permiso denegado)\""))
        assertTrue(!row.contains("https://www.google.com/maps"))
    }
}
