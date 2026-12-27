package com.angel.chileprecio

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.angel.chileprecio.databinding.ActivityScannerBinding
import com.angel.chileprecio.logic.BarcodeFormats
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import com.angel.chileprecio.logic.PriceParser
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ScannerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScannerBinding
    private lateinit var scanner: BarcodeScanner
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var torchOn = false
    private var cameraBound = false

    @Volatile
    private var processingResult = false

    private var extractedPrice: Double? = null
    private var scannedRaw: String? = null
    private var scannedFormat: Int = BarcodeFormats.QR_CODE

    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            showCameraUi()
            startCamera()
        } else {
            val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            showPermissionPanel(permanentlyDenied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(BarcodeFormats.ALL_FORMATS)
                .build()
        )

        binding.btnClose.setOnClickListener { finish() }
        binding.btnTorch.setOnClickListener { toggleTorch() }
        binding.btnRescan.setOnClickListener { resetScan() }
        binding.btnCopyCode.setOnClickListener { copyCode() }
        binding.btnUsePrice.setOnClickListener { usePrice() }
        binding.btnGrantPermission.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        binding.btnOpenSettings.setOnClickListener { openAppSettings() }
        binding.btnPermissionBack.setOnClickListener { finish() }

        binding.overlay.setPaused(false)

        if (hasCameraPermission()) {
            showCameraUi()
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        // Si el usuario activó el permiso desde Ajustes, retomamos la cámara automáticamente.
        if (hasCameraPermission() && binding.permissionPanel.visibility == View.VISIBLE) {
            showCameraUi()
            startCamera()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { scanner.close() }
        runCatching { analyzerExecutor.shutdown() }
        runCatching { cameraProvider?.unbindAll() }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun showCameraUi() {
        binding.previewView.visibility = View.VISIBLE
        binding.overlay.visibility = View.VISIBLE
        binding.tvHint.visibility = View.VISIBLE
        binding.cardResult.visibility = View.GONE
        binding.permissionPanel.visibility = View.GONE
        binding.topBar.visibility = View.VISIBLE
        resetScanState()
        binding.overlay.setPaused(false)
    }

    private fun resetScanState() {
        processingResult = false
        extractedPrice = null
        scannedRaw = null
    }

    private fun showPermissionPanel(permanentlyDenied: Boolean) {
        binding.overlay.setPaused(true)
        binding.tvHint.visibility = View.GONE
        binding.cardResult.visibility = View.GONE
        binding.permissionPanel.visibility = View.VISIBLE
        binding.tvPermissionTitle.text = "Permiso de cámara"
        binding.tvPermissionText.text = if (permanentlyDenied) {
            "El permiso de cámara está bloqueado. Activá \"Cámara\" en los ajustes de ChilePrecio para poder escanear códigos y QR."
        } else {
            getString(R.string.scanner_permission_text)
        }
        binding.btnGrantPermission.visibility = if (permanentlyDenied) View.GONE else View.VISIBLE
        binding.btnOpenSettings.visibility = if (permanentlyDenied) View.VISIBLE else View.GONE
        binding.btnPermissionBack.visibility = View.VISIBLE
    }

    private fun showErrorPanel(title: String, message: String) {
        binding.overlay.setPaused(true)
        binding.tvHint.visibility = View.GONE
        binding.cardResult.visibility = View.GONE
        binding.permissionPanel.visibility = View.VISIBLE
        binding.tvPermissionTitle.text = title
        binding.tvPermissionText.text = message
        binding.btnGrantPermission.visibility = View.GONE
        binding.btnOpenSettings.visibility = View.GONE
        binding.btnPermissionBack.visibility = View.VISIBLE
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
            )
        }
    }

    private fun startCamera() {
        if (cameraBound) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analyzerExecutor, BarcodeAnalyzer())

                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
                cameraBound = true
                val hasFlash = camera?.cameraInfo?.hasFlashUnit() == true
                binding.btnTorch.isEnabled = hasFlash
                binding.btnTorch.alpha = if (hasFlash) 1f else 0.35f
                updateTorchUi()
            } catch (e: Exception) {
                showErrorPanel(
                    "No se pudo abrir la cámara",
                    "Revisá que la cámara no esté siendo usada por otra app e intentá de nuevo."
                )
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleTorch() {
        val cam = camera ?: return
        val newState = !torchOn
        runCatching { cam.cameraControl.enableTorch(newState) }
            .onSuccess {
                torchOn = newState
                updateTorchUi()
            }
    }

    private fun updateTorchUi() {
        binding.btnTorch.setImageResource(if (torchOn) R.drawable.ic_flash_off else R.drawable.ic_flash_on)
        binding.btnTorch.contentDescription = getString(if (torchOn) R.string.scanner_flash_on else R.string.scanner_flash_off)
    }

    private inner class BarcodeAnalyzer : ImageAnalysis.Analyzer {
        @ExperimentalGetImage
        override fun analyze(imageProxy: ImageProxy) {
            if (processingResult) {
                imageProxy.close()
                return
            }
            val mediaImage = imageProxy.image
            if (mediaImage == null) {
                imageProxy.close()
                return
            }
            val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            scanner.process(input)
                .addOnSuccessListener { barcodes ->
                    if (processingResult) return@addOnSuccessListener
                    val barcode = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() || !it.displayValue.isNullOrBlank() }
                        ?: return@addOnSuccessListener
                    val raw = (barcode.rawValue ?: barcode.displayValue ?: "").trim()
                    if (raw.isNotEmpty()) {
                        runOnUiThread { onBarcodeDetected(raw, barcode.format) }
                    }
                }
                .addOnCompleteListener { imageProxy.close() }
        }
    }

    private fun onBarcodeDetected(raw: String, format: Int) {
        if (processingResult || isFinishing) return
        processingResult = true
        scannedRaw = raw
        scannedFormat = format
        extractedPrice = PriceParser.extractPrice(raw, format)

        vibrate()
        binding.overlay.setPaused(true)
        binding.tvHint.visibility = View.GONE
        showResultPanel(raw, format, extractedPrice)
    }

    private fun showResultPanel(raw: String, format: Int, price: Double?) {
        binding.tvFormat.text = PriceParser.formatLabel(format)
        binding.tvCode.text = raw
        if (price != null) {
            binding.tvResultPrice.text = "Precio detectado: ${Fmt.money(price, Currency.CLP)}"
            binding.tvResultPrice.visibility = View.VISIBLE
            binding.btnUsePrice.visibility = View.VISIBLE
            binding.tvResultMsg.text = "Se aplicará como monto en pesos chilenos y la consulta quedará registrada con tu ubicación."
        } else {
            binding.tvResultPrice.visibility = View.GONE
            binding.btnUsePrice.visibility = View.GONE
            binding.tvResultMsg.text = if (PriceParser.isProductBarcode(raw, format) || format in BarcodeFormats.productFormats) {
                "Es un código de producto: identifica el artículo, pero no incluye el precio. Copialo o ingresá el monto manualmente."
            } else {
                "El código no contiene un precio. Podés copiarlo o volver e ingresar el monto manualmente."
            }
        }
        binding.cardResult.visibility = View.VISIBLE
        binding.cardResult.alpha = 0f
        binding.cardResult.translationY = 48f
        binding.cardResult.animate().alpha(1f).translationY(0f).setDuration(180L).start()
    }

    private fun resetScan() {
        resetScanState()
        binding.cardResult.visibility = View.GONE
        binding.tvHint.visibility = View.VISIBLE
        binding.overlay.setPaused(false)
    }

    private fun usePrice() {
        val price = extractedPrice ?: return
        val raw = scannedRaw ?: return
        val isQr = PriceParser.isQrFormat(scannedFormat)
        val data = Intent().apply {
            putExtra(ScanExtras.PRICE, price)
            putExtra(ScanExtras.CODE, raw)
            putExtra(ScanExtras.FORMAT, PriceParser.formatLabel(scannedFormat))
            putExtra(ScanExtras.SOURCE, if (isQr) com.angel.chileprecio.data.LogSource.SCAN_QR else com.angel.chileprecio.data.LogSource.SCAN_BARCODE)
        }
        setResult(RESULT_OK, data)
        finish()
    }

    private fun copyCode() {
        val raw = scannedRaw ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Código escaneado", raw))
        Toast.makeText(this, "Código copiado", Toast.LENGTH_SHORT).show()
    }

    private fun vibrate() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

}
