package com.angel.chileprecio

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.angel.chileprecio.logic.BarcodeFormats
import com.angel.chileprecio.logic.PriceParser
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Prueba real del lector ML Kit incluido en la app, con imágenes de QR y código de barras
 * guardadas en androidTest/assets. Se ejecuta en un dispositivo con:
 *   gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class BarcodeScannerInstrumentedTest {

    private lateinit var scanner: BarcodeScanner

    @Before
    fun setUp() {
        scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(BarcodeFormats.ALL_FORMATS)
                .build()
        )
    }

    @After
    fun tearDown() {
        scanner.close()
    }

    private fun assetBitmap(name: String) = InstrumentationRegistry.getInstrumentation().context.assets.open(name).use {
        BitmapFactory.decodeStream(it)
    }

    private fun scan(name: String): Barcode {
        val bitmap = assetBitmap(name)
        assertNotNull("No se pudo cargar $name", bitmap)
        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodes = Tasks.await(scanner.process(image), 25, TimeUnit.SECONDS)
        assertTrue("ML Kit no detectó ningún código en $name", barcodes.isNotEmpty())
        return barcodes.first()
    }

    @Test
    fun constantesCoincidenConMlKit() {
        assertEquals(Barcode.FORMAT_QR_CODE, BarcodeFormats.QR_CODE)
        assertEquals(Barcode.FORMAT_EAN_13, BarcodeFormats.EAN_13)
        assertEquals(Barcode.FORMAT_CODE_128, BarcodeFormats.CODE_128)
        assertEquals(Barcode.FORMAT_UPC_A, BarcodeFormats.UPC_A)
        assertEquals(Barcode.FORMAT_ALL_FORMATS, BarcodeFormats.ALL_FORMATS)
    }

    @Test
    fun qrConPrecioSeLeeYSeExtraeElMonto() {
        val barcode = scan("qr_precio.png")
        val raw = barcode.rawValue ?: barcode.displayValue
        assertNotNull(raw)
        assertEquals(Barcode.FORMAT_QR_CODE, barcode.format)
        assertTrue("Contenido inesperado: $raw", raw!!.contains("12.990"))
        assertEquals(12_990.0, PriceParser.extractPrice(raw, barcode.format)!!, 0.001)
    }

    @Test
    fun qrConUrlYTotalSeLeeYSeExtraeElMonto() {
        val barcode = scan("qr_url.png")
        val raw = barcode.rawValue ?: barcode.displayValue
        assertNotNull(raw)
        assertTrue("Contenido inesperado: $raw", raw!!.contains("total=15990"))
        assertEquals(15_990.0, PriceParser.extractPrice(raw, barcode.format)!!, 0.001)
    }

    @Test
    fun codigoDeBarrasDeProductoSeLeePeroNoSeConfundeConPrecio() {
        val barcode = scan("barcode_code128.gif")
        val raw = barcode.rawValue ?: barcode.displayValue
        assertNotNull(raw)
        assertEquals(Barcode.FORMAT_CODE_128, barcode.format)
        assertEquals("7801234567890", raw)
        assertNull(PriceParser.extractPrice(raw!!, barcode.format))
        assertTrue(PriceParser.isProductBarcode(raw, barcode.format))
    }
}
