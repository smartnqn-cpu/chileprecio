package com.angel.chileprecio

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.databinding.ActivityImagePriceBinding
import com.angel.chileprecio.databinding.ItemPriceCandidateBinding
import com.angel.chileprecio.logic.BarcodeFormats
import com.angel.chileprecio.logic.Fmt
import com.angel.chileprecio.logic.OcrPriceParser
import com.angel.chileprecio.logic.PriceCandidate
import com.angel.chileprecio.logic.PriceParser
import com.google.android.gms.tasks.Tasks
import com.google.android.material.card.MaterialCardView
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Lee precios en pesos chilenos desde una imagen elegida de la galería:
 *  - OCR con ML Kit Text Recognition (modelo latino incluido en la app, sin internet).
 *  - Detección del código de barras de producto si aparece en la foto (ML Kit Barcode).
 * El usuario elige entre los precios encontrados (la oferta se muestra primero) y lo devuelve
 * a MainActivity para convertirlo y registrarlo con ubicación.
 */
class ImagePriceActivity : AppCompatActivity() {

    private lateinit var binding: ActivityImagePriceBinding

    private var textRecognizer: TextRecognizer? = null
    private var barcodeScanner: BarcodeScanner? = null

    private var currentUri: Uri? = null
    private var candidates: List<PriceCandidate> = emptyList()
    private var selectedIndex = 0
    private var detectedCode: String? = null
    private var detectedFormat: String? = null

    private var analysisJob: Job? = null
    private var analysisToken = 0

    private val pickLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            loadImage(uri)
        } else if (currentUri == null) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImagePriceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClose.setOnClickListener { finish() }
        binding.btnChangeImage.setOnClickListener { pickImage() }
        binding.btnPickAnother.setOnClickListener { pickImage() }
        binding.btnUsePrice.setOnClickListener { useSelectedPrice() }

        val restored = savedInstanceState?.getString(KEY_URI)
        if (restored != null) {
            loadImage(Uri.parse(restored))
        } else {
            pickImage()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        currentUri?.let { outState.putString(KEY_URI, it.toString()) }
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisJob?.cancel()
        runCatching { textRecognizer?.close() }
        runCatching { barcodeScanner?.close() }
    }

    private fun pickImage() {
        pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun loadImage(uri: Uri) {
        currentUri = uri
        analysisToken++
        analysisJob?.cancel()
        showLoading()
        val token = analysisToken
        analysisJob = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodeBitmap(uri) }
            if (token != analysisToken) return@launch
            if (bitmap == null) {
                showError(
                    "No se pudo abrir la imagen",
                    "Probá con una foto en JPG, PNG o AVIF. En versiones anteriores a Android 12 puede que el formato AVIF no se pueda abrir; usá JPG o PNG."
                )
                return@launch
            }
            binding.ivPreview.setImageBitmap(bitmap)

            val outcome = withContext(Dispatchers.IO) { analyzeBitmap(bitmap, token) }
            if (token != analysisToken) return@launch
            detectedCode = outcome.code
            detectedFormat = outcome.format
            if (outcome.candidates.isEmpty()) {
                val message = if (!outcome.code.isNullOrBlank()) {
                    "Se leyó el código ${outcome.code} (${outcome.format ?: "código"}), pero no se encontró un precio en la imagen. Ingresá el monto manualmente."
                } else {
                    "No se encontró un precio en pesos chilenos. Probá con una foto más nítida donde se vea el valor con $ o separador de miles (por ejemplo, $ 79.900)."
                }
                showError("No se encontraron precios", message)
            } else {
                candidates = outcome.candidates
                selectedIndex = 0
                showResults()
            }
        }
    }

    private fun textClient(): TextRecognizer =
        textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { textRecognizer = it }

    private fun barcodeClient(): BarcodeScanner =
        barcodeScanner ?: BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(BarcodeFormats.ALL_FORMATS).build()
        ).also { barcodeScanner = it }

    private data class AnalysisOutcome(val candidates: List<PriceCandidate>, val code: String?, val format: String?)

    private fun analyzeBitmap(bitmap: Bitmap, token: Int): AnalysisOutcome {
        if (token != analysisToken) return AnalysisOutcome(emptyList(), null, null)
        val image = InputImage.fromBitmap(bitmap, 0)

        val text = runCatching {
            Tasks.await(textClient().process(image), 25, TimeUnit.SECONDS)
        }.getOrNull()
        if (token != analysisToken) return AnalysisOutcome(emptyList(), null, null)

        val blocks = text?.textBlocks?.map { block -> block.lines.map { it.text } } ?: emptyList()
        val prices = OcrPriceParser.extract(blocks)

        val barcode = runCatching {
            Tasks.await(barcodeClient().process(image), 20, TimeUnit.SECONDS)
                .firstOrNull { !it.rawValue.isNullOrBlank() }
        }.getOrNull()
        val code = barcode?.rawValue?.trim()?.takeIf { it.isNotEmpty() }
        val format = barcode?.let { PriceParser.formatLabel(it.format) }
        return AnalysisOutcome(prices, code, format)
    }

    private fun decodeBitmap(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val maxDim = 1800
                if (w > 0 && h > 0 && maxOf(w, h) > maxDim) {
                    val scale = maxDim.toFloat() / maxOf(w, h)
                    decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 1800)
                inJustDecodeBounds = false
            }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
    }.getOrNull()

    private fun sampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= maxDim || h / 2 >= maxDim) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample
    }

    private fun showLoading() {
        binding.ivPreview.setImageResource(R.drawable.ic_image)
        binding.loadingPanel.visibility = View.VISIBLE
        binding.cardError.visibility = View.GONE
        binding.resultsPanel.visibility = View.GONE
        binding.btnChangeImage.isEnabled = false
        binding.btnChangeImage.alpha = 0.5f
        candidates = emptyList()
        selectedIndex = 0
        detectedCode = null
        detectedFormat = null
    }

    private fun showError(title: String, message: String) {
        binding.loadingPanel.visibility = View.GONE
        binding.cardError.visibility = View.VISIBLE
        binding.resultsPanel.visibility = View.GONE
        binding.tvErrorTitle.text = title
        binding.tvErrorText.text = message
        binding.btnChangeImage.isEnabled = true
        binding.btnChangeImage.alpha = 1f
    }

    private fun showResults() {
        binding.loadingPanel.visibility = View.GONE
        binding.cardError.visibility = View.GONE
        binding.resultsPanel.visibility = View.VISIBLE
        binding.btnChangeImage.isEnabled = true
        binding.btnChangeImage.alpha = 1f

        binding.candidatesContainer.removeAllViews()
        candidates.forEachIndexed { index, candidate ->
            val item = ItemPriceCandidateBinding.inflate(layoutInflater, binding.candidatesContainer, false)
            item.tvCandidateAmount.text = Fmt.rate(candidate.amount, 0)
            item.tvCandidateTag.text = candidate.tag
            item.tvCandidateTag.setTextColor(
                ContextCompat.getColor(
                    this,
                    when (candidate.tag) {
                        "Oferta" -> R.color.primary
                        "Precio normal" -> R.color.text_tertiary
                        else -> R.color.text_secondary
                    }
                )
            )
            item.tvCandidateRaw.text = "Leído en la imagen: \"${candidate.rawText}\""
            item.cardCandidate.setOnClickListener { selectCandidate(index) }
            binding.candidatesContainer.addView(item.root)
        }

        if (!detectedCode.isNullOrBlank()) {
            binding.barcodeBox.visibility = View.VISIBLE
            binding.tvBarcodeInfo.text =
                "Código de producto detectado: $detectedCode (${detectedFormat ?: "código"}). Se guardará junto con el precio de la foto."
        } else {
            binding.barcodeBox.visibility = View.GONE
        }

        binding.tvCandidatesHint.text = if (candidates.size == 1) {
            "Se encontró un precio en la imagen. Verificá que sea el correcto antes de usarlo."
        } else {
            "Se encontraron ${candidates.size} precios. Elegí el que querés convertir y registrar; la oferta aparece primero."
        }
        selectCandidate(0)
    }

    private fun selectCandidate(index: Int) {
        if (index !in candidates.indices) return
        selectedIndex = index
        for (i in 0 until binding.candidatesContainer.childCount) {
            val child = binding.candidatesContainer.getChildAt(i)
            val card = child as? MaterialCardView ?: continue
            val selected = i == index
            card.strokeWidth = dp(if (selected) 2 else 1)
            card.strokeColor = ContextCompat.getColor(this, if (selected) R.color.primary else R.color.stroke_soft)
            child.findViewById<RadioButton>(R.id.rbSelect)?.isChecked = selected
        }
        binding.btnUsePrice.text = "Usar ${Fmt.rate(candidates[index].amount, 0)}"
    }

    private fun useSelectedPrice() {
        val candidate = candidates.getOrNull(selectedIndex) ?: return
        val data = Intent().apply {
            putExtra(ScanExtras.PRICE, candidate.amount)
            putExtra(ScanExtras.SOURCE, LogSource.PHOTO)
            detectedCode?.takeIf { it.isNotBlank() }?.let { putExtra(ScanExtras.CODE, it) }
            detectedFormat?.takeIf { it.isNotBlank() }?.let { putExtra(ScanExtras.FORMAT, it) }
        }
        setResult(RESULT_OK, data)
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val KEY_URI = "image_uri"
    }
}
