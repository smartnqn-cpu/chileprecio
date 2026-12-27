package com.angel.chileprecio

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.util.Pair
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.angel.chileprecio.data.CsvBuilder
import com.angel.chileprecio.data.CsvExporter
import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.data.PurchasePdfExporter
import com.angel.chileprecio.data.PurchaseReport
import com.angel.chileprecio.data.PurchaseSummaryCalculator
import com.angel.chileprecio.data.TripDates
import com.angel.chileprecio.data.TripPreferences
import com.angel.chileprecio.databinding.ActivityLogBinding
import com.angel.chileprecio.databinding.DialogLogDetailBinding
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class LogActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLogBinding
    private lateinit var app: ChilePrecioApp
    private lateinit var adapter: LogAdapter
    private lateinit var tripPrefs: TripPreferences

    private var currentLogs: List<PriceLog> = emptyList()
    private var tempStartDay: Long? = null
    private var tempEndDay: Long? = null

    private val saveCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) exportToUri(uri)
    }

    private val dayFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale("es", "AR"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as ChilePrecioApp
        tripPrefs = TripPreferences(this)

        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey(KEY_TEMP_START)) tempStartDay = savedInstanceState.getLong(KEY_TEMP_START)
            if (savedInstanceState.containsKey(KEY_TEMP_END)) tempEndDay = savedInstanceState.getLong(KEY_TEMP_END)
        }

        adapter = LogAdapter(
            onClick = { log -> showDetail(log) },
            onPurchasedChanged = { log, checked -> togglePurchased(log, checked) },
        )
        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter
        binding.recycler.isNestedScrollingEnabled = false

        binding.btnBack.setOnClickListener { finish() }
        binding.btnEditTrip.setOnClickListener { pickTripDates() }
        binding.btnClearTrip.setOnClickListener { clearTripDates() }
        binding.btnTempPick.setOnClickListener { pickTempDates() }
        binding.btnTempClear.setOnClickListener {
            tempStartDay = null
            tempEndDay = null
            updateSummaries()
        }
        binding.btnSharePdf.setOnClickListener { sharePdf() }
        binding.btnShareCsv.setOnClickListener { shareCsv() }
        binding.btnSaveAs.setOnClickListener { startSaveAs() }
        binding.btnDeleteAll.setOnClickListener { confirmClearAll() }

        binding.tvExportInfo.text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "La planilla CSV se actualiza sola en Descargas/ChilePrecio/${CsvExporter.FILE_NAME}. El PDF se comparte en vertical (A4)."
        } else {
            "«Guardar planilla» exporta el CSV; «Compartir CSV» lo envía a Drive, Sheets o tu correo. El resumen PDF se comparte en vertical (A4)."
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.logRepository.logs.collect { logs -> render(logs) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        tempStartDay?.let { outState.putLong(KEY_TEMP_START, it) }
        tempEndDay?.let { outState.putLong(KEY_TEMP_END, it) }
    }

    override fun onStart() {
        super.onStart()
        if (isNetworkAvailable(this)) {
            lifecycleScope.launch {
                runCatching { app.logRepository.resolvePendingGeocodes(limit = 50) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lista y resúmenes
    // ---------------------------------------------------------------------------------------------

    private fun render(logs: List<PriceLog>) {
        currentLogs = logs
        adapter.submit(logs)
        val empty = logs.isEmpty()
        binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
        binding.recycler.visibility = if (empty) View.GONE else View.VISIBLE
        val alpha = if (empty) 0.45f else 1f
        binding.btnDeleteAll.isEnabled = !empty
        binding.btnDeleteAll.alpha = alpha
        binding.btnSaveAs.isEnabled = !empty
        binding.btnSaveAs.alpha = alpha
        binding.btnShareCsv.isEnabled = !empty
        binding.btnShareCsv.alpha = alpha
        binding.btnSharePdf.isEnabled = !empty
        binding.btnSharePdf.alpha = alpha
        binding.btnSharePdf.text = if (empty) "Compartir PDF" else "Compartir PDF"

        val total = logs.size
        val bought = logs.count { it.purchased }
        val pending = logs.count { it.locationStatus == LocationStatus.PENDING }
        val located = logs.count { it.locationStatus == LocationStatus.RESOLVED }
        val parts = ArrayList<String>()
        parts.add(if (total == 1) "1 consulta" else "$total consultas")
        if (bought > 0) parts.add(if (bought == 1) "1 comprada" else "$bought compradas")
        if (located > 0) parts.add(if (located == 1) "1 con lugar" else "$located con lugar")
        if (pending > 0) parts.add("$pending esperando Wi-Fi")
        binding.tvSubtitle.text = parts.joinToString(" · ")
        updateSummaries()
    }

    private fun updateSummaries() {
        val logs = currentLogs
        val rates = app.ratesRepository.snapshot()
        val zone = ZoneId.systemDefault()
        val trip = tripPrefs.load()

        // 1) Resumen final del viaje (según las fechas guardadas; si no hay, todas las compras).
        val finalSummary = PurchaseSummaryCalculator.summarize(logs, trip.startDay, trip.endDay, rates, zone)
        val outside = if (trip.isSet) {
            logs.count { it.purchased && !PurchaseSummaryCalculator.inRange(it, trip.startDay, trip.endDay, zone) }
        } else 0

        binding.tvSummaryPeriod.text = if (trip.isSet) {
            "Viaje: ${formatDay(trip.startDay!!)} al ${formatDay(trip.endDay!!)}"
        } else {
            "Sin fechas de viaje: se suman todas las compras tildadas."
        }
        binding.btnEditTrip.text = if (trip.isSet) "Cambiar" else "Definir viaje"
        binding.btnClearTrip.visibility = if (trip.isSet) View.VISIBLE else View.GONE

        binding.tvSummaryTotal.text = Fmt.money(finalSummary.totalClp, Currency.CLP)
        binding.tvSummaryCount.text = buildString {
            append(finalSummary.count).append(if (finalSummary.count == 1) " compra tildada" else " compras tildadas")
            append(" · ").append(logs.size).append(if (logs.size == 1) " consulta en total" else " consultas en total")
            if (outside > 0) append(" · ").append(outside).append(" fuera del viaje, sin sumar")
        }
        binding.tvSummaryUsd.text = Fmt.money(finalSummary.totalUsd, Currency.USD)
        binding.tvSummaryArsTarjeta.text = Fmt.money(finalSummary.totalArsTarjeta, Currency.ARS)
        binding.tvSummaryArsMep.text = Fmt.money(finalSummary.totalArsMep, Currency.ARS)
        binding.tvSummaryArsOficial.text = Fmt.money(finalSummary.totalArsOficial, Currency.ARS)
        binding.tvSummaryNote.text = buildString {
            append("Conversiones calculadas con las cotizaciones actuales: USD/CLP ")
            append(Fmt.number(rates.usdClp, 2)).append(" · tarjeta ").append(Fmt.rate(rates.usdTarjeta))
            append(" · MEP ").append(Fmt.rate(rates.usdMep)).append(" (").append(rates.mepSource).append(")")
            append(" · oficial ").append(Fmt.rate(rates.usdOficial)).append(". Las compras se suman en pesos chilenos.")
        }

        // 2) Sumatoria temporal a demanda: no guarda fechas de viaje ni modifica el resumen final.
        val tempStart = tempStartDay
        val tempEnd = tempEndDay
        if (tempStart != null && tempEnd != null) {
            val tempSummary = PurchaseSummaryCalculator.summarize(logs, tempStart, tempEnd, rates, zone)
            val queriesInRange = PurchaseSummaryCalculator.logsInRange(logs, tempStart, tempEnd, zone).size
            binding.tvTempPeriod.text = "Período consultado: ${formatDay(tempStart)} al ${formatDay(tempEnd)}"
            binding.btnTempPick.text = "Cambiar fechas"
            binding.btnTempClear.visibility = View.VISIBLE
            binding.tempResultContainer.visibility = View.VISIBLE
            binding.tvTempEmpty.visibility = View.GONE
            binding.tvTempTotal.text = Fmt.money(tempSummary.totalClp, Currency.CLP)
            binding.tvTempCount.text = buildString {
                append(tempSummary.count).append(if (tempSummary.count == 1) " compra tildada" else " compras tildadas")
                append(" · ").append(queriesInRange).append(if (queriesInRange == 1) " consulta en el período" else " consultas en el período")
            }
            binding.tvTempEquiv.text = buildString {
                append(Fmt.money(tempSummary.totalUsd, Currency.USD))
                append(" · Tarjeta ").append(Fmt.money(tempSummary.totalArsTarjeta, Currency.ARS))
                append(" · MEP ").append(Fmt.money(tempSummary.totalArsMep, Currency.ARS))
                append(" · Oficial ").append(Fmt.money(tempSummary.totalArsOficial, Currency.ARS))
            }
        } else {
            binding.tvTempPeriod.text = "Consultá un período a demanda sin cambiar el resumen del viaje."
            binding.btnTempPick.text = "Elegir fechas"
            binding.btnTempClear.visibility = View.GONE
            binding.tempResultContainer.visibility = View.GONE
            binding.tvTempEmpty.visibility = View.VISIBLE
        }
    }

    private fun formatDay(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayFormatter)

    // ---------------------------------------------------------------------------------------------
    // Fechas de viaje y consulta temporal
    // ---------------------------------------------------------------------------------------------

    private fun pickTripDates() {
        val current = tripPrefs.load()
        pickDateRange("Fechas del viaje", current.startDay, current.endDay) { start, end ->
            tripPrefs.save(start, end)
            updateSummaries()
            Toast.makeText(this, "Viaje: ${formatDay(start)} al ${formatDay(end)}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearTripDates() {
        tripPrefs.clear()
        updateSummaries()
        Toast.makeText(this, "Fechas de viaje quitadas: se suman todas las compras tildadas.", Toast.LENGTH_LONG).show()
    }

    private fun pickTempDates() {
        pickDateRange("Sumatoria temporal", tempStartDay, tempEndDay) { start, end ->
            tempStartDay = start
            tempEndDay = end
            updateSummaries()
        }
    }

    private fun pickDateRange(title: String, initialStart: Long?, initialEnd: Long?, onPicked: (Long, Long) -> Unit) {
        val builder = MaterialDatePicker.Builder.dateRangePicker().setTitleText(title)
        if (initialStart != null && initialEnd != null) {
            builder.setSelection(Pair(epochDayToUtcMillis(initialStart), epochDayToUtcMillis(initialEnd)))
        }
        val picker = builder.build()
        picker.addOnPositiveButtonClickListener { pair ->
            val startMs = pair.first
            val endMs = pair.second
            if (startMs != null && endMs != null) {
                val a = utcMillisToEpochDay(startMs)
                val b = utcMillisToEpochDay(endMs)
                onPicked(minOf(a, b), maxOf(a, b))
            }
        }
        picker.show(supportFragmentManager, "date_range")
    }

    private fun epochDayToUtcMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun utcMillisToEpochDay(utcMillis: Long): Long =
        Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()

    // ---------------------------------------------------------------------------------------------
    // Tilde de comprada y detalle
    // ---------------------------------------------------------------------------------------------

    private fun togglePurchased(log: PriceLog, checked: Boolean) {
        app.logRepository.setPurchased(log.id, checked)
        if (checked) {
            val trip = tripPrefs.load()
            if (trip.isSet && !PurchaseSummaryCalculator.inRange(log, trip.startDay, trip.endDay)) {
                Toast.makeText(this, "Marcada como comprada, pero está fuera de las fechas del viaje: no se suma al resumen.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showDetail(log: PriceLog) {
        val dialogBinding = DialogLogDetailBinding.inflate(layoutInflater)
        dialogBinding.tvDetail.text = CsvBuilder.describeForDetail(log)
        dialogBinding.btnDetailMap.visibility = if (log.hasCoordinates) View.VISIBLE else View.GONE

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.cbDetailPurchased.setOnCheckedChangeListener(null)
        dialogBinding.cbDetailPurchased.isChecked = log.purchased
        dialogBinding.cbDetailPurchased.setOnCheckedChangeListener { _, checked ->
            togglePurchased(log, checked)
            dialogBinding.tvDetail.text = CsvBuilder.describeForDetail(log.copy(purchased = checked))
        }
        dialogBinding.btnDetailClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnDetailMap.setOnClickListener {
            dialog.dismiss()
            openMap(log)
        }
        dialogBinding.btnDetailDelete.setOnClickListener {
            dialog.dismiss()
            confirmDelete(log)
        }

        dialog.show()
        dialog.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.84f).toInt(),
        )
    }

    private fun openMap(log: PriceLog) {
        val lat = log.lat ?: return
        val lng = log.lng ?: return
        val coords = String.format(Locale.US, "%.6f,%.6f", lat, lng)
        val geoUri = Uri.parse("geo:$coords?q=$coords(${Uri.encode("Consulta de precio")})")
        val webUri = Uri.parse("https://www.google.com/maps?q=$coords")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, geoUri))
        } catch (e: ActivityNotFoundException) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, webUri)) }
                .onFailure { Toast.makeText(this, "No hay una app de mapas instalada", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun confirmDelete(log: PriceLog) {
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Eliminar esta consulta?")
            .setMessage("Se quitará del registro, de la planilla CSV y de los resúmenes de compras.")
            .setPositiveButton("Eliminar") { _, _ ->
                app.logRepository.delete(log.id)
                Toast.makeText(this, "Consulta eliminada", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmClearAll() {
        val count = currentLogs.size
        if (count == 0) return
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Vaciar el registro?")
            .setMessage("Se eliminarán las $count consultas guardadas (incluidas las compras tildadas) y la planilla exportada quedará vacía. Las fechas de viaje se conservan. Esta acción no se puede deshacer.")
            .setPositiveButton("Vaciar") { _, _ ->
                app.logRepository.clear()
                tempStartDay = null
                tempEndDay = null
                updateSummaries()
                Toast.makeText(this, "Registro vaciado", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------------------------------------
    // Exportaciones: PDF vertical y CSV
    // ---------------------------------------------------------------------------------------------

    private fun buildReport(): PurchaseReport {
        val logs = currentLogs
        val rates = app.ratesRepository.snapshot()
        val zone = ZoneId.systemDefault()
        val trip = tripPrefs.load()
        val finalSummary = PurchaseSummaryCalculator.summarize(logs, trip.startDay, trip.endDay, rates, zone)
        val outside = if (trip.isSet) {
            logs.count { it.purchased && !PurchaseSummaryCalculator.inRange(it, trip.startDay, trip.endDay, zone) }
        } else 0
        val tempStart = tempStartDay
        val tempEnd = tempEndDay
        val tempSummary = if (tempStart != null && tempEnd != null) {
            PurchaseSummaryCalculator.summarize(logs, tempStart, tempEnd, rates, zone)
        } else null
        val tempQueries = if (tempStart != null && tempEnd != null) {
            PurchaseSummaryCalculator.logsInRange(logs, tempStart, tempEnd, zone).size
        } else null
        return PurchaseReport(
            generatedAt = System.currentTimeMillis(),
            trip = trip,
            summary = finalSummary,
            totalLogs = logs.size,
            purchasedOutsideTrip = outside,
            temporaryStartDay = tempStart,
            temporaryEndDay = tempEnd,
            temporarySummary = tempSummary,
            temporaryLogsInRange = tempQueries,
            rates = rates,
        )
    }

    private fun sharePdf() {
        if (currentLogs.isEmpty()) {
            Toast.makeText(this, "Todavía no hay consultas para resumir", Toast.LENGTH_SHORT).show()
            return
        }
        val report = buildReport()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                PurchasePdfExporter.createShareIntent(applicationContext, report)
            }
            result.onSuccess { startActivity(it) }
                .onFailure { Toast.makeText(this@LogActivity, "No se pudo generar el PDF: ${it.message ?: "error"}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun shareCsv() {
        val logs = currentLogs
        if (logs.isEmpty()) {
            Toast.makeText(this, "Todavía no hay consultas para compartir", Toast.LENGTH_SHORT).show()
            return
        }
        CsvExporter.createShareIntent(this, logs)
            .onSuccess { startActivity(it) }
            .onFailure { Toast.makeText(this, "No se pudo preparar la planilla: ${it.message ?: "error"}", Toast.LENGTH_LONG).show() }
    }

    private fun startSaveAs() {
        val logs = currentLogs
        if (logs.isEmpty()) {
            Toast.makeText(this, "Todavía no hay consultas para guardar", Toast.LENGTH_SHORT).show()
            return
        }
        val name = "registro_precios_chileprecio_${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.csv"
        runCatching { saveCsvLauncher.launch(name) }
            .onFailure { Toast.makeText(this, "No hay una app de archivos disponible", Toast.LENGTH_SHORT).show() }
    }

    private fun exportToUri(uri: Uri) {
        val logs = currentLogs
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { CsvExporter.writeToUri(this@LogActivity, uri, logs) }
            Toast.makeText(
                this@LogActivity,
                if (result.ok) "Planilla guardada" else result.message,
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        private const val KEY_TEMP_START = "temp_start_day"
        private const val KEY_TEMP_END = "temp_end_day"
    }
}
