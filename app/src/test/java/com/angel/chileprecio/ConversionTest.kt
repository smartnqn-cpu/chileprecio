package com.angel.chileprecio

import com.angel.chileprecio.data.RatesSnapshot
import com.angel.chileprecio.logic.ConversionEngine
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConversionTest {

    private val rates = RatesSnapshot(
        usdClp = 1017.05,
        usdOficial = 1655.0,
        usdTarjeta = 2151.5,
        usdMepMercado = 1928.8,
        fetchedAt = 1_700_000_000_000L,
        source = "DolarHoy",
        sourceDetail = "test",
    )

    @Test
    fun `convierte pesos chilenos a dolares y a pesos argentinos con tarjeta oficial y MEP`() {
        val r = ConversionEngine.convert(10_000.0, Currency.CLP, rates)
        val usd = 10_000.0 / 1017.05
        assertNotNull(r.usd)
        assertEquals(usd, r.usd!!, 1e-9)
        assertEquals(10_000.0, r.clp!!, 1e-9)
        assertEquals(usd * 2151.5, r.arsTarjeta!!, 1e-6)
        assertEquals(usd * 1655.0, r.arsOficial!!, 1e-6)
        assertEquals(usd * 1928.8, r.arsMep!!, 1e-6)
        assertNull(r.clpTarjeta)
        assertNull(r.clpMep)
    }

    @Test
    fun `convierte dolares a pesos chilenos y argentinos`() {
        val r = ConversionEngine.convert(10.0, Currency.USD, rates)
        assertEquals(10_170.5, r.clp!!, 1e-9)
        assertEquals(21_515.0, r.arsTarjeta!!, 1e-9)
        assertEquals(16_550.0, r.arsOficial!!, 1e-9)
        assertEquals(19_288.0, r.arsMep!!, 1e-9)
    }

    @Test
    fun `convierte pesos argentinos a pesos chilenos por dolar tarjeta oficial y MEP`() {
        val r = ConversionEngine.convert(21_515.0, Currency.ARS, rates)
        assertEquals(10.0, r.usdTarjeta!!, 1e-9)
        assertEquals(10_170.5, r.clpTarjeta!!, 1e-9)
        assertEquals(13.0, r.usdOficial!!, 1e-9)
        assertEquals(13.0 * 1017.05, r.clpOficial!!, 1e-6)
        assertEquals(21_515.0 / 1928.8, r.usdMep!!, 1e-9)
        assertEquals((21_515.0 / 1928.8) * 1017.05, r.clpMep!!, 1e-6)
        assertNull(r.arsTarjeta)
        assertNull(r.arsMep)
    }

    @Test
    fun `el MEP manual reemplaza al MEP de mercado y se conserva en el JSON`() {
        val manual = rates.copy(mepManual = 1850.0)
        assertEquals(1850.0, manual.usdMep, 1e-9)
        assertEquals("Santander (manual)", manual.mepSource)
        assertEquals(1928.8, manual.usdMepMercado, 1e-9)
        assertEquals(true, manual.isMepManual)

        val restored = RatesSnapshot.fromJson(manual.toJson())
        assertEquals(1850.0, restored.usdMep, 1e-9)
        assertEquals(1928.8, restored.usdMepMercado, 1e-9)
        assertEquals(true, restored.isMepManual)
        val automatic = restored.copy(mepManual = null)
        assertEquals(1928.8, automatic.usdMep, 1e-9)
        assertEquals(false, automatic.isMepManual)
    }

    @Test
    fun `formatea numeros y montos en formato argentino`() {
        assertEquals("1.234,50", Fmt.number(1234.5, 2))
        assertEquals("0,50", Fmt.number(0.5, 2))
        assertEquals("1.234.567", Fmt.number(1234567.0, 0))
        assertEquals("ARS 21.154", Fmt.money(21_154.31, Currency.ARS))
        assertEquals("CLP 10.000", Fmt.money(10_000.0, Currency.CLP))
        assertEquals("USD 9,83", Fmt.money(9.8323, Currency.USD))
        assertEquals("USD 0,0050", Fmt.money(0.005, Currency.USD))
        assertEquals("$2.151,50", Fmt.rate(2151.5))
        assertEquals("$1.655,00", Fmt.rate(1655.0))
        assertEquals("-33.43120", Fmt.coords(-33.4312, -70.6123).substringBefore(","))
        assertEquals("-33.43120, -70.61230", Fmt.coords(-33.4312, -70.6123))
    }

    @Test
    fun `valida rangos razonables de cotizaciones`() {
        assertEquals(true, rates.isValid())
        assertEquals(false, rates.copy(usdClp = 0.0).isValid())
        assertEquals(false, rates.copy(usdTarjeta = 10.0).isValid())
        assertEquals(false, rates.copy(usdMepMercado = 0.0).isValid())
        assertEquals(false, rates.copy(mepManual = 5.0).isValid())
        assertEquals(true, rates.copy(mepManual = 1900.0).isValid())
    }
}
