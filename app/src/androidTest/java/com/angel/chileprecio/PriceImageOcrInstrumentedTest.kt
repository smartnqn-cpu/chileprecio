package com.angel.chileprecio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.angel.chileprecio.logic.BarcodeFormats
import com.angel.chileprecio.logic.OcrPriceParser
import com.angel.chileprecio.logic.PriceParser
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * Prueba real de OCR + código de barras sobre la foto de la etiqueta de Falabella
 * (precio normal $139.900, oferta $79.900, EAN 0653569983101).
 * Se ejecuta en un dispositivo con: gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class PriceImageOcrInstrumentedTest {

    private lateinit var textRecognizer: TextRecognizer
    private lateinit var barcodeScanner: BarcodeScanner

    @Before
    fun setUp() {
        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        barcodeScanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(BarcodeFormats.ALL_FORMATS).build()
        )
    }

    @After
    fun tearDown() {
        textRecognizer.close()
        barcodeScanner.close()
    }

    private fun assetBytes(name: String): ByteArray {
        val ctx = InstrumentationRegistry.getInstrumentation().context
        return ctx.assets.open(name).use { input ->
            val out = ByteArrayOutputStream()
            input.copyTo(out)
            out.toByteArray()
        }
    }

    private fun decodeAsset(name: String): Bitmap {
        val bytes = assetBytes(name)
        if (name.endsWith(".avif", ignoreCase = true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun blocksOf(bitmap: Bitmap): List<List<String>> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = Tasks.await(textRecognizer.process(image), 25, TimeUnit.SECONDS)
        return text.textBlocks.map { block -> block.lines.map { it.text } }
    }

    private fun assertFalabellaPrices(bitmap: Bitmap) {
        val blocks = blocksOf(bitmap)
        val debugText = blocks.joinToString("\n---\n") { it.joinToString("\n") }
        val candidates = OcrPriceParser.extract(blocks)
        val amounts = candidates.map { it.amount }
        assertTrue("No se detectó $79.900. OCR:\n$debugText\nDetectados: $amounts", amounts.contains(79_900.0))
        assertTrue("No se detectó $139.900. OCR:\n$debugText\nDetectados: $amounts", amounts.contains(139_900.0))
        assertEquals("La oferta debe quedar primero. OCR:\n$debugText\nDetectados: $candidates", 79_900.0, candidates.first().amount, 0.001)
        assertEquals("Etiqueta inesperada. OCR:\n$debugText\nDetectados: $candidates", "Oferta", candidates.first().tag)
        assertEquals("Se esperaban exactamente 2 precios. OCR:\n$debugText\nDetectados: $candidates", 2, candidates.size)
    }

    @Test
    fun ocrDetectaOfertaYPrecionNormalEnLaFoto() {
        val bitmap = decodeAsset("precio_falabella.png")
        assertNotNull(bitmap)
        assertFalabellaPrices(bitmap)
    }

    @Test
    fun codigoDeBarrasDeLaFotoSeLeeYNoSeConfundeConPrecio() {
        val bitmap = decodeAsset("precio_falabella.png")
        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodes = Tasks.await(barcodeScanner.process(image), 20, TimeUnit.SECONDS)
        val barcode = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
        assertNotNull("No se detectó el código de barras de la etiqueta", barcode)
        val raw = barcode!!.rawValue!!
        // ML Kit puede devolver el EAN-13 sin el cero inicial (como UPC-A de 12 dígitos).
        assertTrue("Código inesperado: $raw (formato ${barcode.format})", raw == "653569983101" || raw == "0653569983101")
        assertTrue("Formato inesperado: ${barcode.format}", barcode.format == BarcodeFormats.EAN_13 || barcode.format == BarcodeFormats.UPC_A)
        assertNull(PriceParser.extractPrice(raw, barcode.format))
        assertTrue(PriceParser.isProductBarcode(raw, barcode.format))
    }

    @Test
    fun imagenAvifOriginalSeDecodificaYSeLeenLosPrecios() {
        assumeTrue("La decodificación AVIF requiere Android 12 o superior", Build.VERSION.SDK_INT >= 31)
        val bitmap = decodeAsset("precio_falabella.avif")
        assertNotNull(bitmap)
        assertEquals(800, bitmap.width)
        assertEquals(520, bitmap.height)
        assertFalabellaPrices(bitmap)
    }
}
