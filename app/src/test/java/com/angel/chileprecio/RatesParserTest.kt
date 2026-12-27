package com.angel.chileprecio

import com.angel.chileprecio.data.RatesParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RatesParserTest {

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun `lee dolar oficial y tarjeta de la portada real de DolarHoy`() {
        val html = resource("dolarhoy_home.html")
        val parsed = RatesParser.parseDolarHoyAr(html)
        assertNotNull(parsed)
        assertEquals(1655.0, parsed!!.oficialVenta, 0.001)
        assertEquals(2151.5, parsed.tarjetaVenta, 0.001)
        assertEquals(1928.8, parsed.mepVenta!!, 0.001)
    }

    @Test
    fun `lee el dolar en Chile de DolarHoy cl`() {
        val html = resource("dolarhoy_cl.html")
        val value = RatesParser.parseDolarHoyCl(html)
        assertNotNull(value)
        assertEquals(1017.05, value!!, 0.001)
    }

    @Test
    fun `devuelve null cuando el HTML no tiene las cotizaciones`() {
        assertNull(RatesParser.parseDolarHoyAr("<html><body>Sin datos</body></html>"))
        assertNull(RatesParser.parseDolarHoyCl("<html><body>Sin datos</body></html>"))
    }

    @Test
    fun `lee respaldo de DolarAPI`() {
        val oficial = """{"moneda":"USD","casa":"oficial","compra":1605,"venta":1655}"""
        val tarjeta = """{"moneda":"USD","casa":"tarjeta","compra":2086.5,"venta":2151.5}"""
        assertEquals(1655.0, RatesParser.parseDolarApiVenta(oficial)!!, 0.001)
        assertEquals(2151.5, RatesParser.parseDolarApiVenta(tarjeta)!!, 0.001)
        assertNull(RatesParser.parseDolarApiVenta("no es json"))
    }

    @Test
    fun `lee respaldos del dolar en Chile`() {
        val mindicador = """{"version":"1.7.0","codigo":"dolar","serie":[{"fecha":"2026-12-24T03:00:00.000Z","valor":1017.05}]}"""
        assertEquals(1017.05, RatesParser.parseMindicadorDolar(mindicador)!!, 0.001)

        val erApi = """{"result":"success","base_code":"USD","rates":{"USD":1,"CLP":1015.4}}"""
        assertEquals(1015.4, RatesParser.parseErApiClp(erApi)!!, 0.001)
        assertNull(RatesParser.parseErApiClp("""{"result":"error"}"""))
    }
}
