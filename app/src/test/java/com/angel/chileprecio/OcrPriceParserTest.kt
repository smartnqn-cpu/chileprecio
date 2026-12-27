package com.angel.chileprecio

import com.angel.chileprecio.logic.OcrPriceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPriceParserTest {

    @Test
    fun `detecta la oferta y el precio normal de una etiqueta Falabella`() {
        val blocks = listOf(
            listOf("EDAD: 8 AÑOS EN ADELANTE", "Conserve esta información"),
            listOf("falabella.", "0 653569983101", "REBELLE SECRET AGENT", "$ 139.900"),
            listOf("falabella.", "OFERTA", "$ 79.900"),
        )
        val prices = OcrPriceParser.extract(blocks)
        assertEquals(2, prices.size)
        assertEquals(79_900.0, prices[0].amount, 0.001)
        assertEquals("Oferta", prices[0].tag)
        assertEquals(139_900.0, prices[1].amount, 0.001)
        assertTrue(prices[1].tag != "Oferta")
    }

    @Test
    fun `marca como oferta el precio mas bajo cuando OFERTA aparece en otro bloque`() {
        // Bloques reales que devuelve ML Kit con la foto de Falabella:
        val blocks = listOf(
            listOf("L478400"),
            listOf("falobella."),
            listOf("0'653569983101", "NREBELLE SECRET AGENT"),
            listOf("EDAD: 8 ANOS EN ADELANTE", "Conserve esta informacion p"),
            listOf("79 9"),
            listOf("folabella."),
            listOf("OFERTA E"),
            listOf("e1 pis", "$ 139.900 $ 79.900P"),
        )
        val prices = OcrPriceParser.extract(blocks)
        assertEquals(2, prices.size)
        assertEquals(79_900.0, prices[0].amount, 0.001)
        assertEquals("Oferta", prices[0].tag)
        assertEquals(139_900.0, prices[1].amount, 0.001)
        assertEquals("Precio", prices[1].tag)
    }

    @Test
    fun `prioriza la oferta aunque el precio anterior aparezca primero`() {
        val blocks = listOf(
            listOf("ANTES", "$ 139.900"),
            listOf("AHORA", "$ 79.900"),
        )
        val prices = OcrPriceParser.extract(blocks)
        assertEquals(79_900.0, prices.first().amount, 0.001)
        assertEquals("Oferta", prices.first().tag)
        assertEquals("Precio normal", prices.last().tag)
    }

    @Test
    fun `reconoce simbolo de peso separadores y confusiones tipicas de OCR`() {
        val blocks = listOf(
            listOf("$ 12.990"),
            listOf("$1.590"),
            listOf("S 4.500"),
            listOf("$ 79.9OO"),
            listOf("$ 1O.990"),
            listOf("$ 12,5"),
        )
        val prices = OcrPriceParser.extract(blocks).associateBy { it.amount }
        assertTrue(prices.containsKey(12_990.0))
        assertTrue(prices.containsKey(1_590.0))
        assertTrue(prices.containsKey(4_500.0))
        assertTrue(prices.containsKey(79_900.0))
        assertTrue(prices.containsKey(10_990.0))
        assertTrue(prices.containsKey(12.5))
    }

    @Test
    fun `ignora codigos de barras edades y telefonos`() {
        val blocks = listOf(
            listOf("0 653569983101"),
            listOf("EDAD: 8 AÑOS EN ADELANTE"),
            listOf("Conserve esta información para cualquier consulta"),
            listOf("MADE IN CHINA 00-7-1 74478600"),
        )
        val prices = OcrPriceParser.extract(blocks)
        assertTrue(prices.isEmpty())
    }

    @Test
    fun `no confunde el numero de codigo de barras cuando hay un precio`() {
        val blocks = listOf(
            listOf("0 653569983101", "$ 79.900"),
        )
        val prices = OcrPriceParser.extract(blocks)
        assertEquals(1, prices.size)
        assertEquals(79_900.0, prices[0].amount, 0.001)
    }

    @Test
    fun `acepta enteros sin separador como respaldo cuando no hay otro formato`() {
        val prices = OcrPriceParser.extract(listOf(listOf("PRECIO 15990")))
        assertEquals(1, prices.size)
        assertEquals(15_990.0, prices[0].amount, 0.001)
    }

    @Test
    fun `varios precios sin pistas se ordenan de menor a mayor`() {
        val prices = OcrPriceParser.extract(listOf(listOf("$ 5.990", "$ 3.990", "$ 12.990")))
        assertEquals(listOf(3_990.0, 5_990.0, 12_990.0), prices.map { it.amount })
    }

    @Test
    fun `ignora montos absurdamente grandes`() {
        val prices = OcrPriceParser.extract(listOf(listOf("$ 999.999.999")))
        assertTrue(prices.isEmpty())
    }
}
