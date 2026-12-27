package com.angel.chileprecio

import com.angel.chileprecio.logic.BarcodeFormats
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.PriceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceParserTest {

    @Test
    fun `interpreta montos escritos en formato argentino y chileno`() {
        assertEquals(10_000.0, PriceParser.parseLocaleNumber("10.000")!!, 1e-9)
        assertEquals(10_000.0, PriceParser.parseLocaleNumber("$ 10.000")!!, 1e-9)
        assertEquals(12_990.0, PriceParser.parseLocaleNumber("12,990")!!, 1e-9)
        assertEquals(1_234_567.89, PriceParser.parseLocaleNumber("1.234.567,89")!!, 1e-9)
        assertEquals(1_234_567.89, PriceParser.parseLocaleNumber("1,234,567.89")!!, 1e-9)
        assertEquals(1_234.0, PriceParser.parseLocaleNumber("1.234")!!, 1e-9)
        assertEquals(1234.0, PriceParser.parseLocaleNumber("1234")!!, 1e-9)
        assertEquals(1.5, PriceParser.parseLocaleNumber("1,5")!!, 1e-9)
        assertEquals(0.5, PriceParser.parseLocaleNumber("0,5")!!, 1e-9)
        assertEquals(10_000.0, PriceParser.parseAmountInput("10.000", Currency.CLP)!!, 1e-9)
        assertEquals(9.83, PriceParser.parseAmountInput("9.83", Currency.USD)!!, 1e-9)
        assertEquals(1.017, PriceParser.parseAmountInput("1.017", Currency.USD)!!, 1e-9)
        assertEquals(10.0, PriceParser.parseAmountInput("10.000", Currency.USD)!!, 1e-9)
        assertNull(PriceParser.parseLocaleNumber(""))
        assertNull(PriceParser.parseLocaleNumber("abc"))
    }

    @Test
    fun `extrae precios desde textos y simbolos`() {
        assertEquals(12_990.0, PriceParser.extractPrice("$12.990", BarcodeFormats.QR_CODE)!!, 1e-9)
        assertEquals(24_500.0, PriceParser.extractPrice("PRECIO: $ 24.500", BarcodeFormats.QR_CODE)!!, 1e-9)
        assertEquals(7_500.0, PriceParser.extractPrice("Total: 7.500 CLP", BarcodeFormats.QR_CODE)!!, 1e-9)
        assertEquals(12_990.0, PriceParser.extractPrice("12990", BarcodeFormats.QR_CODE)!!, 1e-9)
        assertEquals(1_599.0, PriceParser.extractPrice("CLP 1.599", BarcodeFormats.QR_CODE)!!, 1e-9)
    }

    @Test
    fun `extrae precios desde URLs y JSON`() {
        assertEquals(
            15_990.0,
            PriceParser.extractPrice("https://pago.cl/boleta?total=15990&moneda=CLP", BarcodeFormats.QR_CODE)!!,
            1e-9,
        )
        assertEquals(
            4_500.0,
            PriceParser.extractPrice("https://pago.cl/?monto%3D4500", BarcodeFormats.QR_CODE)!!,
            1e-9,
        )
        assertEquals(
            12_990.0,
            PriceParser.extractPrice("""{"boleta":{"total":12990,"items":[{"precio":1000}]}}""", BarcodeFormats.QR_CODE)!!,
            1e-9,
        )
        assertEquals(
            8_500.0,
            PriceParser.extractPrice("""{"detalle":[{"nombre":"Cafe","precio":"$8.500"}]}""", BarcodeFormats.QR_CODE)!!,
            1e-9,
        )
    }

    @Test
    fun `no confunde codigos de producto con precios`() {
        assertNull(PriceParser.extractPrice("7801234567890", BarcodeFormats.EAN_13))
        assertNull(PriceParser.extractPrice("12990", BarcodeFormats.CODE_128))
        assertNull(PriceParser.extractPrice("7801234567890", BarcodeFormats.QR_CODE))
        assertNull(PriceParser.extractPrice("HOLA MUNDO", BarcodeFormats.QR_CODE))
        assertEquals("EAN-13", PriceParser.formatLabel(BarcodeFormats.EAN_13))
        assertEquals("QR", PriceParser.formatLabel(BarcodeFormats.QR_CODE))
        assertEquals(true, PriceParser.isProductBarcode("7801234567890", BarcodeFormats.EAN_13))
    }
}
