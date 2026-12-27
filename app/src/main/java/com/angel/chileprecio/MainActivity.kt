package com.angel.chileprecio

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.data.MepBank
import com.angel.chileprecio.data.MepBanks
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.data.RatesSnapshot
import com.angel.chileprecio.data.RatesState
import com.angel.chileprecio.databinding.ActivityMainBinding
import com.angel.chileprecio.databinding.DialogMepBinding
import com.angel.chileprecio.location.LocationHelper
import com.angel.chileprecio.logic.ConversionEngine
import com.angel.chileprecio.logic.ConversionResult
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import com.angel.chileprecio.logic.PriceParser
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: ChilePrecioApp

    private var currency: Currency = Currency.CLP
    private var latestConversion: ConversionResult? = null

    private var isOnline = false
    private var isWifi = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var refreshAnimator: ObjectAnimator? = null

    private var savingLog = false
    private var pendingLogRequest: PendingLogRequest? = null
    private var pendingSaveFromScan = false
    private var lastAutoRefreshRequestAt = 0L

    private data class PendingLogRequest(
        val conversion: ConversionResult,
        val rates: RatesSnapshot,
        val source: String,
        val barcodeRaw: String? = null,
        val barcodeFormat: String? = null,
        val fromScan: Boolean = false,
    )

    private val scannerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val price = data.getDoubleExtra(ScanExtras.PRICE, 0.0)
            if (price <= 0.0) return@registerForActivityResult
            val code = data.getStringExtra(ScanExtras.CODE)
            val format = data.getStringExtra(ScanExtras.FORMAT)
            val source = data.getStringExtra(ScanExtras.SOURCE) ?: LogSource.SCAN_QR
            applyScannedPrice(price, code, format, source)
        }
    }

    private val imagePriceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val price = data.getDoubleExtra(ScanExtras.PRICE, 0.0)
            if (price <= 0.0) return@registerForActivityResult
            applyScannedPrice(
                price = price,
                code = data.getStringExtra(ScanExtras.CODE),
                format = data.getStringExtra(ScanExtras.FORMAT),
                source = LogSource.PHOTO,
            )
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val request = pendingLogRequest
        pendingLogRequest = null
        if (request != null) {
            if (granted) {
                saveLogWithLocation(request)
            } else {
                saveLogWithoutLocation(request)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as ChilePrecioApp

        setupConverter()
        setupListeners()
        updateCurrencyUi()
        renderEmptyResults()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.ratesRepository.state.collect { state -> renderRates(state) }
                }
                launch {
                    app.logRepository.logs.collect { logs -> renderRecent(logs) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        registerNetworkCallback()
        refreshNetworkState()
        // Si la app ya estaba abierta y hay Wi-Fi, buscamos lugares pendientes al volver.
        if (isWifi) {
            maybeAutoRefresh(initial = true)
            maybeResolveGeocodes()
        }
    }

    override fun onStop() {
        super.onStop()
        unregisterNetworkCallback()
        refreshAnimator?.cancel()
        refreshAnimator = null
        binding.btnRefresh.rotation = 0f
    }

    override fun onResume() {
        super.onResume()
        // Al volver del registro o del escáner, refrescamos la vista previa.
        renderRecent(app.logRepository.logs.value)
        updateSaveButtonState()
    }

    // ---------------------------------------------------------------------------------------------
    // Conversor
    // ---------------------------------------------------------------------------------------------

    private fun setupConverter() {
        binding.etAmount.doAfterTextChanged { recomputeConversion() }
        binding.etAmount.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard()
                binding.etAmount.clearFocus()
                true
            } else false
        }
    }

    private fun setupListeners() {
        binding.btnCurClp.setOnClickListener { selectCurrency(Currency.CLP) }
        binding.btnCurUsd.setOnClickListener { selectCurrency(Currency.USD) }
        binding.btnCurArs.setOnClickListener { selectCurrency(Currency.ARS) }

        binding.btnScan.setOnClickListener {
            hideKeyboard()
            scannerLauncher.launch(Intent(this, ScannerActivity::class.java))
        }

        binding.btnPhoto.setOnClickListener {
            hideKeyboard()
            imagePriceLauncher.launch(Intent(this, ImagePriceActivity::class.java))
        }

        binding.btnSave.setOnClickListener { onManualSaveClicked() }
        binding.btnRefresh.setOnClickListener { manualRefresh() }
        binding.cardRates.setOnClickListener { showRatesInfoDialog() }
        binding.btnSeeAll.setOnClickListener { openLog() }
        binding.btnMepEdit.setOnClickListener { showMepDialog() }
        binding.cardMep.setOnClickListener { showMepDialog() }
    }

    private fun selectCurrency(newCurrency: Currency) {
        if (newCurrency == currency) return
        val oldCurrency = currency
        val amount = PriceParser.parseAmountInput(binding.etAmount.text?.toString(), oldCurrency)
        val rates = app.ratesRepository.snapshot()
        currency = newCurrency
        if (amount != null && amount > 0.0) {
            val converted = equivalentAmount(amount, oldCurrency, newCurrency, rates)
            if (converted != null) {
                binding.etAmount.setText(editNumber(converted, newCurrency))
                binding.etAmount.setSelection(binding.etAmount.text?.length ?: 0)
            }
        }
        updateCurrencyUi()
        recomputeConversion()
    }

    /** Convierte el monto mostrado al cambiar de moneda, siguiendo la vía del dólar tarjeta. */
    private fun equivalentAmount(amount: Double, from: Currency, to: Currency, rates: RatesSnapshot): Double? {
        if (from == to) return amount
        val conv = runCatching { ConversionEngine.convert(amount, from, rates) }.getOrNull() ?: return null
        val clpViaTarjeta = conv.clp ?: conv.clpTarjeta
        val usdViaTarjeta = conv.usd ?: conv.usdTarjeta
        val arsViaTarjeta = conv.arsTarjeta
        return when (to) {
            Currency.CLP -> clpViaTarjeta
            Currency.USD -> usdViaTarjeta
            Currency.ARS -> arsViaTarjeta
        }
    }

    private fun editNumber(value: Double, target: Currency): String {
        val decimals = when (target) {
            Currency.CLP, Currency.ARS -> 0
            Currency.USD -> 2
        }
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    private fun updateCurrencyUi() {
        binding.btnCurClp.isSelected = currency == Currency.CLP
        binding.btnCurUsd.isSelected = currency == Currency.USD
        binding.btnCurArs.isSelected = currency == Currency.ARS

        binding.tilAmount.prefixText = if (currency == Currency.USD) "US$" else "$"
        binding.tilAmount.suffixText = currency.code
        binding.tilAmount.hint = "Monto"

        val labels: List<String>
        val values: List<Double>
        when (currency) {
            Currency.CLP -> {
                labels = listOf("1.000", "5.000", "10.000", "20.000", "50.000")
                values = listOf(1_000.0, 5_000.0, 10_000.0, 20_000.0, 50_000.0)
            }

            Currency.USD -> {
                labels = listOf("10", "20", "50", "100", "200")
                values = listOf(10.0, 20.0, 50.0, 100.0, 200.0)
            }

            Currency.ARS -> {
                labels = listOf("5.000", "10.000", "20.000", "50.000", "100.000")
                values = listOf(5_000.0, 10_000.0, 20_000.0, 50_000.0, 100_000.0)
            }
        }
        val chips = listOf(binding.chip1, binding.chip2, binding.chip3, binding.chip4, binding.chip5)
        chips.forEachIndexed { index, chip ->
            chip.text = labels[index]
            chip.setOnClickListener {
                binding.etAmount.setText(editNumber(values[index], currency))
                binding.etAmount.setSelection(binding.etAmount.text?.length ?: 0)
                recomputeConversion()
            }
        }
    }

    private fun recomputeConversion() {
        val rates = app.ratesRepository.snapshot()
        val amount = PriceParser.parseAmountInput(binding.etAmount.text?.toString(), currency)
        if (amount == null || amount <= 0.0) {
            latestConversion = null
            renderEmptyResults()
            return
        }
        val conv = runCatching { ConversionEngine.convert(amount, currency, rates) }.getOrNull()
        latestConversion = conv
        if (conv == null) renderEmptyResults() else renderConversion(conv, rates)
    }

    private fun resetResultLabelsForCurrency() {
        if (currency == Currency.ARS) {
            binding.tvTarjetaLabel.text = "Con dólar tarjeta"
            binding.tvTarjetaBadge.text = "VÍA TARJETA"
            binding.tvOficialLabel.text = "Con dólar oficial"
            binding.tvOficialBadge.text = "VÍA OFICIAL"
            binding.tvMepLabel.text = "Con dólar MEP"
            binding.tvUsdLabel.text = "En dólares"
            binding.tvUsdBadge.text = "USD"
            binding.tvResultMode.text = "A pesos chilenos y dólares"
        } else {
            binding.tvTarjetaLabel.text = "Pagando con tarjeta"
            binding.tvTarjetaBadge.text = "DÓLAR TARJETA"
            binding.tvOficialLabel.text = "Al dólar oficial"
            binding.tvOficialBadge.text = "DÓLAR OFICIAL"
            binding.tvMepLabel.text = "Si pagás con dólar MEP"
            binding.tvUsdLabel.text = if (currency == Currency.CLP) "En dólares" else "En pesos chilenos"
            binding.tvUsdBadge.text = if (currency == Currency.CLP) "USD" else "CLP"
            binding.tvResultMode.text = "En pesos argentinos"
        }
    }

    /** Actualiza el badge y la ayuda de la tarjeta MEP según el banco elegido y si hay valor cargado. */
    private fun updateMepCardChrome(rates: RatesSnapshot) {
        val settings = app.ratesRepository.mepSettings()
        val bank = settings.activeBank()
        binding.tvMepBadge.text = when {
            rates.isMepManual -> "MEP ${bank.badge}"
            settings.isMarket && rates.mepMercadoSource.contains("DolarAPI") -> "MEP · DOLARAPI"
            settings.isMarket && rates.isReference -> "MEP · REFERENCIA"
            else -> "MEP · MERCADO"
        }
        binding.tvMepHint.text = when {
            rates.isMepManual -> "Usando el valor de ${bank.name} que cargaste · Tocá para cambiarlo"
            !settings.isMarket -> "${bank.name} sin valor cargado: se usa la referencia de mercado · Tocá para cargar el tuyo"
            else -> "Tocá para elegir tu banco y cargar el valor MEP que ves en tu home banking"
        }
    }

    private fun renderEmptyResults() {
        resetResultLabelsForCurrency()
        updateMepCardChrome(app.ratesRepository.snapshot())
        binding.tvResultTarjeta.text = if (currency == Currency.ARS) "CLP 0" else "ARS 0"
        binding.tvResultOficial.text = if (currency == Currency.ARS) "CLP 0" else "ARS 0"
        binding.tvResultMep.text = if (currency == Currency.ARS) "CLP 0" else "ARS 0"
        binding.tvResultUsd.text = if (currency == Currency.USD) "CLP 0" else "USD 0"
        when (currency) {
            Currency.CLP -> {
                binding.tvBreakdownTarjeta.text = "Ingresá un precio en pesos chilenos para ver cuánto pagarías con tarjeta."
                binding.tvBreakdownOficial.text = "También vas a ver el equivalente al dólar oficial."
                binding.tvBreakdownMep.text = "Y cuánto sería si comprás dólares al MEP para pagar."
                binding.tvBreakdownUsd.text = "Y el monto en dólares que se cobra en el resumen."
            }

            Currency.USD -> {
                binding.tvBreakdownTarjeta.text = "Ingresá un monto en dólares para ver cuánto pagarías con tarjeta."
                binding.tvBreakdownOficial.text = "También vas a ver el equivalente al dólar oficial."
                binding.tvBreakdownMep.text = "Y el equivalente si usás dólares MEP."
                binding.tvBreakdownUsd.text = "Y su equivalente en pesos chilenos."
            }

            Currency.ARS -> {
                binding.tvBreakdownTarjeta.text = "Ingresá un monto en pesos argentinos para ver cuántos pesos chilenos equivalen según el dólar tarjeta."
                binding.tvBreakdownOficial.text = "Y cuántos pesos chilenos equivalen según el dólar oficial."
                binding.tvBreakdownMep.text = "Y cuántos pesos chilenos equivalen según el dólar MEP."
                binding.tvBreakdownUsd.text = "También vas a ver cuántos dólares representan según cada cotización."
            }
        }
        binding.tvDiff.text = "Ingresá un monto para comparar el dólar tarjeta con el dólar oficial."
        updateSaveButtonState()
    }

    private fun renderConversion(conv: ConversionResult, rates: RatesSnapshot) {
        resetResultLabelsForCurrency()
        updateMepCardChrome(rates)
        val pct = ((rates.usdTarjeta / rates.usdOficial) - 1.0) * 100.0
        if (conv.isArsInput) {
            val ars = Fmt.money(conv.amount, Currency.ARS)
            binding.tvResultTarjeta.text = Fmt.money(conv.clpTarjeta, Currency.CLP)
            binding.tvBreakdownTarjeta.text =
                "$ars ÷ ${Fmt.rate(rates.usdTarjeta)} × ${Fmt.rate(rates.usdClp)} = ${Fmt.money(conv.usdTarjeta, Currency.USD)}"

            binding.tvResultOficial.text = Fmt.money(conv.clpOficial, Currency.CLP)
            binding.tvBreakdownOficial.text =
                "$ars ÷ ${Fmt.rate(rates.usdOficial)} × ${Fmt.rate(rates.usdClp)} = ${Fmt.money(conv.usdOficial, Currency.USD)}"

            binding.tvResultMep.text = Fmt.money(conv.clpMep, Currency.CLP)
            binding.tvBreakdownMep.text =
                "$ars ÷ ${Fmt.rate(rates.usdMep)} × ${Fmt.rate(rates.usdClp)} = ${Fmt.money(conv.usdMep, Currency.USD)}"

            binding.tvResultUsd.text = Fmt.money(conv.usdTarjeta, Currency.USD)
            binding.tvBreakdownUsd.text =
                "Al oficial: ${Fmt.money(conv.usdOficial, Currency.USD)} · Al MEP: ${Fmt.money(conv.usdMep, Currency.USD)} · $ars ÷ ${Fmt.rate(rates.usdTarjeta)}"

            val diffClp = (conv.clpOficial ?: 0.0) - (conv.clpTarjeta ?: 0.0)
            binding.tvDiff.text =
                "Al oficial obtenés ${Fmt.money(diffClp, Currency.CLP)} más que con el dólar tarjeta: el tarjeta está ${Fmt.number(pct, 1)}% arriba del oficial."
        } else {
            binding.tvResultTarjeta.text = Fmt.money(conv.arsTarjeta, Currency.ARS)
            binding.tvBreakdownTarjeta.text =
                "${Fmt.money(conv.usd, Currency.USD)} × ${Fmt.rate(rates.usdTarjeta)} (dólar tarjeta) · ${Fmt.money(conv.clp, Currency.CLP)} ÷ ${Fmt.rate(rates.usdClp)}"

            binding.tvResultOficial.text = Fmt.money(conv.arsOficial, Currency.ARS)
            binding.tvBreakdownOficial.text =
                "${Fmt.money(conv.usd, Currency.USD)} × ${Fmt.rate(rates.usdOficial)} (dólar oficial)"

            binding.tvResultMep.text = Fmt.money(conv.arsMep, Currency.ARS)
            binding.tvBreakdownMep.text =
                "${Fmt.money(conv.usd, Currency.USD)} × ${Fmt.rate(rates.usdMep)} (dólar MEP)"

            if (conv.currency == Currency.CLP) {
                binding.tvResultUsd.text = Fmt.money(conv.usd, Currency.USD)
                binding.tvBreakdownUsd.text =
                    "${Fmt.money(conv.clp, Currency.CLP)} ÷ ${Fmt.rate(rates.usdClp)} (USD/CLP)"
            } else {
                binding.tvResultUsd.text = Fmt.money(conv.clp, Currency.CLP)
                binding.tvBreakdownUsd.text =
                    "${Fmt.money(conv.usd, Currency.USD)} × ${Fmt.rate(rates.usdClp)} (USD/CLP)"
            }

            val diff = (conv.arsTarjeta ?: 0.0) - (conv.arsOficial ?: 0.0)
            binding.tvDiff.text =
                "El dólar tarjeta está ${Fmt.number(pct, 1)}% arriba del oficial: pagarías ${Fmt.money(diff, Currency.ARS)} más que al oficial."
        }
        updateSaveButtonState()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etAmount.windowToken, 0)
    }

    // ---------------------------------------------------------------------------------------------
    // Cotizaciones y estado de red
    // ---------------------------------------------------------------------------------------------

    private fun renderRates(state: RatesState) {
        val snap = state.snapshot
        val settings = app.ratesRepository.mepSettings()
        val bank = settings.activeBank()
        binding.tvUsdClp.text = Fmt.number(snap.usdClp, 2)
        binding.tvOficial.text = Fmt.rate(snap.usdOficial)
        binding.tvTarjeta.text = Fmt.rate(snap.usdTarjeta)
        binding.tvMepRate.text = Fmt.rate(snap.usdMep)
        binding.tvMepSource.text = when {
            snap.isMepManual -> "${bank.name} · manual"
            snap.isReference -> "Referencia precargada"
            else -> snap.mepMercadoSource
        }
        binding.btnMepEdit.text = when {
            snap.isMepManual -> "Cambiar banco"
            !settings.isMarket -> "Cargar valor"
            else -> "Elegir banco"
        }
        binding.tvSourceBadge.text = snap.source
        binding.tvRatesUpdated.text = if (snap.isReference) {
            "Valores de referencia precargados"
        } else {
            "Actualizado ${Fmt.relative(snap.fetchedAt)} · ${Fmt.time(snap.fetchedAt)}"
        }
        updateStatusUi(state)
        updateLoadingAnimation(state.loading)
        recomputeConversion()
    }

    private fun updateStatusUi(state: RatesState) {
        val snap = state.snapshot
        val primary = color(R.color.primary)
        val warning = color(R.color.warning)
        val blue = color(R.color.wifi)
        when {
            state.loading -> {
                setPill("● Actualizando cotizaciones…", primary)
                binding.tvStatusDetail.text = "Consultando DolarHoy.com y DolarHoy.cl…"
            }

            isWifi && !snap.isReference -> {
                val fresh = System.currentTimeMillis() - snap.fetchedAt < TimeUnit.MINUTES.toMillis(20)
                setPill(
                    if (fresh) "● Wi-Fi · actualizado ${Fmt.relative(snap.fetchedAt)}"
                    else "● Wi-Fi · última act. ${Fmt.relative(snap.fetchedAt)}",
                    primary,
                )
                binding.tvStatusDetail.text = if (state.lastError != null) {
                    "No se pudo actualizar: ${state.lastError}. Se muestran los últimos datos guardados."
                } else snap.sourceDetail
            }

            isWifi -> {
                setPill("● Wi-Fi · sin cotizaciones nuevas", warning)
                binding.tvStatusDetail.text = buildString {
                    if (state.lastError != null) append(state.lastError).append(' ')
                    append(snap.sourceDetail)
                }
            }

            isOnline && !snap.isReference -> {
                setPill("● En línea · actualizado ${Fmt.relative(snap.fetchedAt)}", blue)
                binding.tvStatusDetail.text = if (state.lastError != null) {
                    "No se pudo actualizar: ${state.lastError}. Se muestran los últimos datos guardados."
                } else snap.sourceDetail
            }

            isOnline -> {
                setPill("● En línea · valores de referencia", warning)
                binding.tvStatusDetail.text = "Conectate a Wi-Fi para actualizar automáticamente las cotizaciones."
            }

            !snap.isReference -> {
                setPill("● Sin conexión · datos guardados", warning)
                binding.tvStatusDetail.text = snap.sourceDetail
            }

            else -> {
                setPill("● Sin conexión · valores de referencia", warning)
                binding.tvStatusDetail.text = if (state.lastError != null) {
                    "No se pudo actualizar: ${state.lastError}"
                } else {
                    "Se actualizarán solos al detectar Wi-Fi."
                }
            }
        }
    }

    private fun setPill(text: String, colorInt: Int) {
        binding.tvStatus.text = text
        binding.tvStatus.setTextColor(colorInt)
        val bg = Color.argb(40, Color.red(colorInt), Color.green(colorInt), Color.blue(colorInt))
        binding.tvStatus.backgroundTintList = ColorStateList.valueOf(bg)
    }

    private fun updateLoadingAnimation(loading: Boolean) {
        if (loading) {
            if (refreshAnimator == null) {
                refreshAnimator = ObjectAnimator.ofFloat(binding.btnRefresh, View.ROTATION, 0f, 360f).apply {
                    duration = 950L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                }
                refreshAnimator?.start()
            }
        } else {
            refreshAnimator?.cancel()
            refreshAnimator = null
            binding.btnRefresh.rotation = 0f
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread {
                    refreshNetworkState()
                    if (isWifi) {
                        maybeAutoRefresh(initial = false)
                        maybeResolveGeocodes()
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                runOnUiThread {
                    refreshNetworkState()
                    if (isWifi) {
                        maybeAutoRefresh(initial = false)
                        maybeResolveGeocodes()
                    }
                }
            }

            override fun onLost(network: Network) {
                runOnUiThread { refreshNetworkState() }
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.unregisterNetworkCallback(callback) }
        networkCallback = null
    }

    private fun refreshNetworkState() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork
        val caps = if (network != null) cm?.getNetworkCapabilities(network) else null
        isOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        isWifi = isOnline && caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        updateStatusUi(app.ratesRepository.state.value)
    }

    private fun maybeAutoRefresh(initial: Boolean) {
        if (!isWifi) return
        val state = app.ratesRepository.state.value
        if (state.loading) return
        val now = System.currentTimeMillis()
        if (!initial && now - lastAutoRefreshRequestAt < 20_000L) return
        val snapshot = state.snapshot
        val stale = snapshot.isReference || now - snapshot.fetchedAt > TimeUnit.MINUTES.toMillis(5) || state.lastError != null
        if (!stale) return
        lastAutoRefreshRequestAt = now
        lifecycleScope.launch {
            val ok = app.ratesRepository.refresh(force = false)
            if (ok && isWifi) maybeResolveGeocodes()
        }
    }

    private fun maybeResolveGeocodes() {
        if (app.logRepository.logs.value.none { it.locationStatus == LocationStatus.PENDING }) return
        lifecycleScope.launch {
            runCatching { app.logRepository.resolvePendingGeocodes(limit = 30) }
        }
    }

    private fun manualRefresh() {
        if (app.ratesRepository.state.value.loading) return
        if (!isOnline) {
            Snackbar.make(binding.root, "Sin conexión. Se mantienen los últimos valores guardados.", Snackbar.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            val ok = app.ratesRepository.refresh(force = true)
            if (ok) {
                val snap = app.ratesRepository.snapshot()
                Snackbar.make(binding.root, "Cotizaciones actualizadas · ${snap.source}", Snackbar.LENGTH_SHORT).show()
                maybeResolveGeocodes()
            } else {
                val error = app.ratesRepository.state.value.lastError ?: "No se pudieron actualizar las cotizaciones."
                Snackbar.make(binding.root, error, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showRatesInfoDialog() {
        val state = app.ratesRepository.state.value
        val snap = state.snapshot
        val updated = if (snap.isReference) {
            "Valores de referencia precargados (sin conexión)"
        } else {
            "${Fmt.dateTime(snap.fetchedAt)} (${Fmt.relative(snap.fetchedAt)})"
        }
        val mepDetail = if (snap.isMepManual) {
            "${app.ratesRepository.mepSettings().activeBank().name} (manual)"
        } else snap.mepSource
        val message = buildString {
            append("Dólar en Chile (USD/CLP): ").append(Fmt.number(snap.usdClp, 2)).append('\n')
            append("Dólar oficial (venta): ").append(Fmt.rate(snap.usdOficial)).append('\n')
            append("Dólar tarjeta (venta): ").append(Fmt.rate(snap.usdTarjeta)).append('\n')
            append("Dólar MEP (venta): ").append(Fmt.rate(snap.usdMep)).append(" — ").append(mepDetail).append("\n\n")
            append("Última actualización: ").append(updated).append('\n')
            append("Fuente: ").append(snap.source).append('\n')
            if (snap.sourceDetail.isNotBlank()) append(snap.sourceDetail).append("\n\n")
            if (state.lastError != null) append("Último error: ").append(state.lastError).append("\n\n")
            append("Cómo se calcula\n")
            append("• USD = CLP ÷ USD/CLP\n")
            append("• ARS con tarjeta = USD × dólar tarjeta\n")
            append("• ARS al oficial = USD × dólar oficial\n")
            append("• ARS con MEP = USD × dólar MEP\n\n")
            append("El dólar tarjeta incluye las percepciones e impuestos que se aplican al pagar en el exterior. Tu banco o emisor puede aplicar una cotización algo distinta.\n\n")
            append("Dólar MEP: cada banco muestra su cotización dentro del home banking (por ejemplo, en Inversiones → Dólar MEP) y pide usuario y contraseña, así que la app no puede leerla automáticamente. Usa el MEP del mercado (DolarHoy; si falta, DolarAPI) como referencia y te deja elegir tu banco y cargar el valor exacto que ves con el botón «Elegir banco». El valor queda guardado por banco; si no cargás ninguno, sigue usando la referencia de mercado.\n\n")
            append("La app intenta actualizar sola al detectar Wi-Fi y cada 15 minutos mientras haya Wi-Fi. Si DolarHoy no responde, usa DolarAPI y mindicador.cl como respaldo.")
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Fuentes y cálculo")
            .setMessage(message)
            .setPositiveButton("Actualizar ahora") { _, _ -> manualRefresh() }
            .setNegativeButton("Cerrar", null)
            .create()
        dialog.setOnShowListener {
            dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
        }
        dialog.show()
    }

    /**
     * Diálogo para elegir el banco del MEP y cargar el valor que el usuario ve en su home
     * banking. Cada banco recuerda su último valor; si se deja vacío o se elige la referencia
     * de mercado, se usa el MEP de DolarHoy (o DolarAPI si falta).
     */
    private fun showMepDialog() {
        val repo = app.ratesRepository
        val snap = repo.state.value.snapshot
        val settings = repo.mepSettings()
        val db = DialogMepBinding.inflate(layoutInflater)

        val labels = MepBanks.dropdownLabels()
        db.actBank.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, labels))
        db.actBank.setText(MepBanks.labelFor(settings.activeBank()), false)

        var selectedId = settings.activeBankId
        if (!MepBanks.isKnown(selectedId)) selectedId = MepBanks.MARKET_ID

        fun selectedBank(): MepBank = when (selectedId) {
            MepBanks.MARKET_ID -> MepBanks.MARKET
            MepBanks.OTHER_ID -> MepBanks.customBank(db.etCustomBank.text?.toString())
            else -> MepBanks.byId(selectedId) ?: MepBanks.MARKET
        }

        fun updateHelp() {
            if (selectedId == MepBanks.MARKET_ID) return
            val bank = selectedBank()
            db.tvMepBankHelp.text = buildString {
                append("Valor de venta que ves en ").append(bank.name).append(". ")
                append("Vacío = referencia de mercado (").append(Fmt.rate(snap.usdMepMercado)).append(").")
            }
        }

        fun applySelectedBank(id: String, prefillValue: Boolean) {
            selectedId = id
            val isMarket = id == MepBanks.MARKET_ID
            val isOther = id == MepBanks.OTHER_ID
            db.tilCustomBank.visibility = if (isOther) View.VISIBLE else View.GONE
            if (isOther && db.etCustomBank.text.isNullOrBlank()) {
                db.etCustomBank.setText(settings.customName)
                db.etCustomBank.setSelection(db.etCustomBank.text?.length ?: 0)
            }
            if (!isOther) db.tilCustomBank.error = null
            db.tilMep.visibility = if (isMarket) View.GONE else View.VISIBLE
            db.tvMepBankHelp.visibility = if (isMarket) View.GONE else View.VISIBLE
            db.btnMepAuto.visibility = if (isMarket) View.GONE else View.VISIBLE
            db.tilMep.error = null
            if (isMarket) {
                db.etMep.setText("")
            } else if (prefillValue) {
                val saved = settings.savedValue(id)
                db.etMep.setText(if (saved != null) Fmt.number(saved, 2) else "")
            }
            updateHelp()
        }

        db.tvMepMarketInfo.text = buildString {
            append("Mercado ahora: ").append(Fmt.rate(snap.usdMepMercado))
                .append(" · ").append(snap.mepMercadoSource.removePrefix("Mercado · "))
        }
        applySelectedBank(selectedId, prefillValue = true)

        db.actBank.setOnItemClickListener { _, _, position, _ ->
            val id = MepBanks.idForLabel(labels.getOrNull(position))
            applySelectedBank(id, prefillValue = true)
        }
        db.etMep.doAfterTextChanged { db.tilMep.error = null }
        db.etCustomBank.doAfterTextChanged {
            db.tilCustomBank.error = null
            updateHelp()
        }

        fun saveMarket(dialog: AlertDialog) {
            repo.setMepBank(MepBanks.MARKET_ID, null, null)
            recomputeConversion()
            dialog.dismiss()
            val market = repo.snapshot().usdMep
            Snackbar.make(binding.root, "Usando la referencia de mercado: ${Fmt.rate(market)}", Snackbar.LENGTH_LONG).show()
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(db.root)
            .setPositiveButton("Guardar y usar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val id = selectedId
                if (id == MepBanks.MARKET_ID) {
                    saveMarket(dialog)
                    return@setOnClickListener
                }

                var customName: String? = null
                if (id == MepBanks.OTHER_ID) {
                    customName = db.etCustomBank.text?.toString()?.trim().orEmpty()
                    if (customName.isEmpty()) {
                        db.tilCustomBank.error = "Escribí el nombre de tu banco"
                        db.etCustomBank.requestFocus()
                        return@setOnClickListener
                    }
                }

                val raw = db.etMep.text?.toString()?.trim().orEmpty()
                val value = if (raw.isEmpty()) null else PriceParser.parseLocaleNumber(raw)
                if (raw.isNotEmpty() && (value == null || value !in MepBanks.VALUE_RANGE)) {
                    db.tilMep.error = "Ingresá un valor válido, por ejemplo 1.928,80"
                    return@setOnClickListener
                }

                val next = repo.setMepBank(id, customName, value)
                recomputeConversion()
                dialog.dismiss()
                val bank = next.activeBank()
                val message = if (value != null) {
                    "MEP de ${bank.name} guardado: ${Fmt.rate(value)}"
                } else {
                    "${bank.name} sin valor cargado: se usa la referencia de mercado (${Fmt.rate(repo.snapshot().usdMep)})"
                }
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
        }
        db.btnMepAuto.setOnClickListener { saveMarket(dialog) }
        dialog.show()
    }

    // ---------------------------------------------------------------------------------------------
    // Registro de consultas con ubicación
    // ---------------------------------------------------------------------------------------------

    private fun onManualSaveClicked() {
        if (savingLog) return
        val conv = latestConversion
        if (conv == null) {
            Snackbar.make(binding.root, "Ingresá un monto válido para registrar la consulta.", Snackbar.LENGTH_SHORT).show()
            return
        }
        hideKeyboard()
        val request = PendingLogRequest(
            conversion = conv,
            rates = app.ratesRepository.snapshot(),
            source = LogSource.MANUAL,
        )
        startSavingRequest(request)
    }

    private fun applyScannedPrice(price: Double, code: String?, format: String?, source: String) {
        val rates = app.ratesRepository.snapshot()
        val conv = runCatching { ConversionEngine.convert(price, Currency.CLP, rates) }.getOrNull() ?: return
        currency = Currency.CLP
        updateCurrencyUi()
        binding.etAmount.setText(editNumber(price, Currency.CLP))
        binding.etAmount.setSelection(binding.etAmount.text?.length ?: 0)
        recomputeConversion()
        val request = PendingLogRequest(
            conversion = conv,
            rates = rates,
            source = source,
            barcodeRaw = code,
            barcodeFormat = format,
            fromScan = true,
        )
        startSavingRequest(request)
    }

    private fun startSavingRequest(request: PendingLogRequest) {
        if (savingLog) return
        if (LocationHelper.hasPermission(this)) {
            saveLogWithLocation(request)
            return
        }
        pendingLogRequest = request
        MaterialAlertDialogBuilder(this)
            .setTitle("Guardar ubicación de la consulta")
            .setMessage("Para registrar dónde consultaste este precio, ChilePrecio necesita acceder a tu ubicación. Los datos quedan guardados solo en tu teléfono.\n\nSi no lo permitís, la consulta se guarda sin lugar.")
            .setPositiveButton("Permitir") { _, _ ->
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    )
                )
            }
            .setNegativeButton("Guardar sin lugar") { _, _ ->
                pendingLogRequest?.let { saveLogWithoutLocation(it) }
                pendingLogRequest = null
            }
            .setNeutralButton("Cancelar", null)
            .show()
    }

    private fun saveLogWithLocation(request: PendingLogRequest) {
        if (savingLog) return
        savingLog = true
        updateSaveButtonState()
        lifecycleScope.launch {
            try {
                val location = withContext(Dispatchers.IO) {
                    LocationHelper.getCurrentLocation(applicationContext, timeoutMs = 9_000L)
                }
                val status = if (location != null) LocationStatus.PENDING else LocationStatus.NO_SIGNAL
                val log = PriceLog.fromConversion(
                    createdAt = System.currentTimeMillis(),
                    source = request.source,
                    conversion = request.conversion,
                    rates = request.rates,
                    barcodeRaw = request.barcodeRaw,
                    barcodeFormat = request.barcodeFormat,
                    lat = location?.latitude,
                    lng = location?.longitude,
                    accuracy = location?.accuracy,
                    locationTime = location?.time,
                    locationStatus = status,
                )
                app.logRepository.add(log)
                savingLog = false
                updateSaveButtonState()
                showSavedSnackbar(request, hasLocation = location != null)
                if (location != null && isOnline) {
                    lifecycleScope.launch {
                        runCatching { app.logRepository.resolvePendingGeocodes(limit = 20) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                savingLog = false
                updateSaveButtonState()
                Snackbar.make(binding.root, "No se pudo guardar la consulta.", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun saveLogWithoutLocation(request: PendingLogRequest) {
        val log = PriceLog.fromConversion(
            createdAt = System.currentTimeMillis(),
            source = request.source,
            conversion = request.conversion,
            rates = request.rates,
            barcodeRaw = request.barcodeRaw,
            barcodeFormat = request.barcodeFormat,
            lat = null,
            lng = null,
            accuracy = null,
            locationTime = null,
            locationStatus = LocationStatus.NO_PERMISSION,
        )
        app.logRepository.add(log)
        showSavedSnackbar(request, hasLocation = false)
    }

    private fun showSavedSnackbar(request: PendingLogRequest, hasLocation: Boolean) {
        val text = when {
            request.fromScan && hasLocation -> "Precio aplicado y consulta guardada. El lugar se identificará con Wi-Fi."
            request.fromScan -> "Precio aplicado. Consulta guardada sin ubicación."
            hasLocation -> "Consulta guardada en el registro. El lugar se identificará con Wi-Fi."
            else -> "Consulta guardada en el registro sin ubicación."
        }
        Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG)
            .setAction("Ver registro") { openLog() }
            .show()
    }

    private fun updateSaveButtonState() {
        val enabled = latestConversion != null && !savingLog
        binding.btnSave.isEnabled = enabled
        binding.btnSave.alpha = if (enabled) 1f else 0.45f
        binding.btnSave.text = if (savingLog) "Guardando ubicación…" else "Registrar consulta"
        binding.btnScan.isEnabled = !savingLog
        binding.btnScan.alpha = if (savingLog) 0.55f else 1f
        binding.btnPhoto.isEnabled = !savingLog
        binding.btnPhoto.alpha = if (savingLog) 0.55f else 1f
    }

    private fun openLog() {
        startActivity(Intent(this, LogActivity::class.java))
    }

    // ---------------------------------------------------------------------------------------------
    // Vista previa de últimas consultas
    // ---------------------------------------------------------------------------------------------

    private fun renderRecent(logs: List<PriceLog>) {
        binding.recentContainer.removeAllViews()
        val recent = logs.take(3)
        binding.tvRecentEmpty.visibility = if (recent.isEmpty()) View.VISIBLE else View.GONE
        binding.recentContainer.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        binding.btnSeeAll.text = if (logs.isEmpty()) "Ver registro ›" else "Ver registro (${logs.size}) ›"
        recent.forEachIndexed { index, log ->
            binding.recentContainer.addView(buildRecentRow(log))
            if (index < recent.lastIndex) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                    setBackgroundColor(color(R.color.stroke_soft))
                }
                binding.recentContainer.addView(divider)
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun buildRecentRow(log: PriceLog): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, dp(11))
            isClickable = true
            isFocusable = true
            setOnClickListener { openLog() }
        }
        val iconWrap = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_recent_icon)
        }
        val icon = ImageView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            setImageResource(
                when {
                    LogSource.isCameraScan(log.source) -> R.drawable.ic_qr_code_scanner
                    log.source == LogSource.PHOTO -> R.drawable.ic_image
                    else -> R.drawable.ic_location_on
                }
            )
            imageTintList = ColorStateList.valueOf(color(R.color.primary))
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        iconWrap.addView(icon)
        row.addView(iconWrap)

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
                marginEnd = dp(6)
            }
        }
        val title = TextView(this).apply {
            val target = if (log.inputCurrency == Currency.ARS) {
                Fmt.money(log.clpTarjeta, Currency.CLP)
            } else {
                Fmt.money(log.arsTarjeta, Currency.ARS)
            }
            text = "${Fmt.money(log.inputAmount, log.inputCurrency)} → $target"
            textSize = 13.5f
            setTextColor(color(R.color.text_primary))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val subtitle = TextView(this).apply {
            text = "${recentPlaceText(log)} · ${Fmt.dayMonth(log.createdAt)} ${Fmt.time(log.createdAt)}"
            textSize = 11.5f
            setTextColor(color(R.color.text_secondary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        texts.addView(title)
        texts.addView(subtitle)
        row.addView(texts)

        val chevron = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(color(R.color.text_tertiary))
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(chevron)
        return row
    }

    private fun recentPlaceText(log: PriceLog): String {
        val coords = if (log.hasCoordinates) Fmt.coords(log.lat!!, log.lng!!) else null
        return when (log.locationStatus) {
            LocationStatus.RESOLVED -> log.placeName ?: log.placeAddress ?: coords ?: "Lugar identificado"
            LocationStatus.PENDING -> "Lugar pendiente ($coords)"
            LocationStatus.NOT_FOUND -> "Sin dirección ($coords)"
            LocationStatus.NO_PERMISSION -> "Sin ubicación"
            LocationStatus.NO_SIGNAL -> "Sin señal de ubicación"
            else -> coords ?: "Sin ubicación"
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)
}
