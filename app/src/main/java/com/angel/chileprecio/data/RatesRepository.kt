package com.angel.chileprecio.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/**
 * Repositorio único de cotizaciones. Mantiene el último valor válido en memoria y en disco,
 * y actualiza primero desde DolarHoy con respaldos automáticos si algún sitio no responde.
 *
 * El dólar MEP de mercado se toma de DolarHoy y, si falta, de DolarAPI. Cada banco muestra su
 * cotización MEP dentro del home banking (con usuario y contraseña), así que la app no puede
 * leerla automáticamente: el usuario elige su banco y carga el valor que ve, que queda guardado
 * por banco. Si no carga ninguno se usa el MEP de mercado como referencia.
 */
class RatesRepository(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mepPrefs = app.getSharedPreferences(MEP_PREFS, Context.MODE_PRIVATE)

    private var mepSettings: MepSettings
    private val _state: MutableStateFlow<RatesState>
    val state: StateFlow<RatesState>

    init {
        val base = loadBaseSnapshot()
        mepSettings = loadMepSettings(base)
        _state = MutableStateFlow(RatesState(snapshot = applyMepSettings(base, mepSettings)))
        state = _state.asStateFlow()
    }

    private val mutex = Mutex()

    @Volatile
    private var lastAttemptAt = 0L

    fun snapshot(): RatesSnapshot = _state.value.snapshot

    /** Preferencia actual de banco MEP (banco elegido y valores guardados por banco). */
    fun mepSettings(): MepSettings = mepSettings

    /**
     * Actualiza las cotizaciones. Devuelve true si hay datos frescos (recién descargados o
     * suficientemente recientes). [force] ignora la ventana mínima entre intentos.
     */
    suspend fun refresh(force: Boolean = false): Boolean {
        if (!force && System.currentTimeMillis() - lastAttemptAt < MIN_REFRESH_GAP_MS) {
            return _state.value.snapshot.isReference.not() && _state.value.lastError == null
        }
        return mutex.withLock {
            if (!force && System.currentTimeMillis() - lastAttemptAt < MIN_REFRESH_GAP_MS) {
                return@withLock _state.value.snapshot.isReference.not() && _state.value.lastError == null
            }
            val before = _state.value
            _state.value = before.copy(loading = true, lastError = null)
            try {
                // El valor MEP del banco elegido (si existe) se conserva al actualizar el resto.
                val fetched = applyMepSettings(fetchRates(), mepSettings)
                prefs.edit()
                    .putString(KEY_SNAPSHOT, fetched.toJson().toString())
                    .putLong(KEY_LAST_SUCCESS, fetched.fetchedAt)
                    .apply()
                lastAttemptAt = System.currentTimeMillis()
                _state.value = RatesState(snapshot = fetched, loading = false, lastError = null)
                true
            } catch (ce: CancellationException) {
                _state.value = before.copy(loading = false)
                throw ce
            } catch (t: Throwable) {
                lastAttemptAt = System.currentTimeMillis()
                _state.value = before.copy(loading = false, lastError = friendlyError(t))
                false
            }
        }
    }

    /**
     * Elige un banco para el MEP y, opcionalmente, guarda el valor que el usuario ve en su
     * home banking (ARS por USD).
     *
     * - [MepBanks.MARKET_ID]: usa la referencia de mercado (DolarHoy / DolarAPI).
     * - Un banco con [value] válido: guarda/actualiza su valor y lo usa en todas las conversiones.
     * - Un banco con [value] null: borra su valor guardado y usa la referencia de mercado como
     *   respaldo, recordando igual el banco elegido.
     * - [MepBanks.OTHER_ID]: requiere [customName] con el nombre del banco.
     *
     * Queda persistido entre reinicios y actualizaciones.
     */
    fun setMepBank(bankId: String, customName: String? = null, value: Double? = null): MepSettings {
        require(MepBanks.isKnown(bankId)) { "Banco MEP desconocido" }
        val cleanName = customName?.trim().orEmpty()
        if (bankId == MepBanks.OTHER_ID) require(cleanName.isNotEmpty()) { "Escribí el nombre de tu banco" }
        if (value != null) require(value in MepBanks.VALUE_RANGE) { "El valor MEP debe estar entre 100 y 1.000.000" }

        val nextCustom = if (bankId == MepBanks.OTHER_ID) cleanName else mepSettings.customName
        val nextValues = mepSettings.manualValues.toMutableMap()
        if (bankId != MepBanks.MARKET_ID) {
            if (value != null) nextValues[bankId] = value else nextValues.remove(bankId)
        }
        val next = MepSettings(
            activeBankId = bankId,
            customName = nextCustom,
            manualValues = nextValues,
        )
        mepSettings = next
        mepPrefs.edit().putString(KEY_MEP_SETTINGS, next.toJson().toString()).apply()

        val updated = applyMepSettings(_state.value.snapshot, next)
        prefs.edit().putString(KEY_SNAPSHOT, updated.toJson().toString()).apply()
        _state.value = _state.value.copy(snapshot = updated)
        return next
    }

    /**
     * Compatibilidad con versiones anteriores: guarda un MEP manual para el banco activo
     * (Santander si se estaba usando el mercado) o vuelve a la referencia de mercado con null.
     */
    fun setManualMep(value: Double?) {
        if (value == null) {
            setMepBank(MepBanks.MARKET_ID, null, null)
            return
        }
        val current = mepSettings.activeBankId
        val target = if (current == MepBanks.MARKET_ID) "santander" else current
        setMepBank(target, if (target == MepBanks.OTHER_ID) mepSettings.customName else null, value)
    }

    /** Snapshot guardado (sin aplicar la preferencia MEP) o los valores de referencia. */
    private fun loadBaseSnapshot(): RatesSnapshot {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return RatesSnapshot.reference()
        val parsed = runCatching { RatesSnapshot.fromJson(JSONObject(raw)) }.getOrNull()
        return if (parsed != null && parsed.isValid() && !parsed.isReference) parsed else RatesSnapshot.reference()
    }

    /**
     * Lee la preferencia MEP. Si todavía no existe y había un valor manual del formato anterior
     * (solo Santander), lo migra al banco "santander".
     */
    private fun loadMepSettings(base: RatesSnapshot): MepSettings {
        val stored = MepSettings.fromJson(mepPrefs.getString(KEY_MEP_SETTINGS, null))
        if (stored != null) return stored
        val legacy = base.mepManual
        if (legacy != null && legacy in MepBanks.VALUE_RANGE) {
            val migrated = MepSettings(
                activeBankId = "santander",
                customName = "",
                manualValues = mapOf("santander" to legacy),
            )
            mepPrefs.edit().putString(KEY_MEP_SETTINGS, migrated.toJson().toString()).apply()
            return migrated
        }
        return MepSettings()
    }

    /** Aplica el banco elegido: su valor manual si existe o, si no, el MEP de mercado. */
    private fun applyMepSettings(base: RatesSnapshot, settings: MepSettings): RatesSnapshot {
        val manual = settings.manualValue()
        return base.copy(
            mepManual = manual,
            mepManualBank = if (manual != null) settings.activeBank().name else null,
        )
    }

    private data class ArsQuote(
        val oficial: Double,
        val tarjeta: Double,
        val mep: Double,
        val mepBadge: String,
        val source: String,
        val detail: String,
    )

    private data class ClpQuote(val value: Double, val source: String, val detail: String)

    private suspend fun fetchRates(): RatesSnapshot = coroutineScope {
        val arsPrimary = async(Dispatchers.IO) { runCatching { fetchDolarHoyAr() } }
        val clpPrimary = async(Dispatchers.IO) { runCatching { fetchDolarHoyCl() } }

        val ars: ArsQuote = arsPrimary.await().getOrNull()
            ?: withContext(Dispatchers.IO) { fetchArsFallback() }
        val clp: ClpQuote = clpPrimary.await().getOrNull()
            ?: withContext(Dispatchers.IO) { fetchClpFallback() }

        val candidate = RatesSnapshot(
            usdClp = clp.value,
            usdOficial = ars.oficial,
            usdTarjeta = ars.tarjeta,
            usdMepMercado = ars.mep,
            mepMercadoSource = ars.mepBadge,
            mepManual = null,
            fetchedAt = System.currentTimeMillis(),
            source = buildSourceLabel(ars, clp),
            sourceDetail = "${ars.detail} · ${clp.detail}",
            isReference = false,
        )
        RatesParser.validate(candidate)
        candidate
    }

    private fun buildSourceLabel(ars: ArsQuote, clp: ClpQuote): String {
        if (ars.source == "DolarHoy.com" && clp.source == "DolarHoy.cl" && ars.mepBadge.endsWith("DolarHoy")) {
            return "DolarHoy"
        }
        val arsShort = if (ars.source.startsWith("DolarHoy")) "DolarHoy" else ars.source
        val mepShort = when {
            ars.mepBadge.contains("DolarHoy") -> "DolarHoy"
            ars.mepBadge.contains("DolarAPI") -> "DolarAPI"
            else -> "MEP"
        }
        val clpShort = if (clp.source.startsWith("DolarHoy")) "DolarHoy" else clp.source
        return listOf(arsShort, mepShort, clpShort).distinct().joinToString(" + ")
    }

    private fun fetchDolarHoyAr(): ArsQuote {
        val html = Http.get("https://dolarhoy.com/")
        val parsed = RatesParser.parseDolarHoyAr(html)
            ?: throw RatesParseException("No se encontraron el dólar oficial, el tarjeta y el MEP en DolarHoy.")
        var mep = parsed.mepVenta
        var mepBadge = "Mercado · DolarHoy"
        var mepDetail = "Dólar MEP (venta): DolarHoy.com"
        if (mep == null) {
            val fallbackMep = runCatching { fetchMepDolarApi() }.getOrNull()
            if (fallbackMep != null) {
                mep = fallbackMep
                mepBadge = "Mercado · DolarAPI"
                mepDetail = "Dólar MEP (venta): DolarAPI (respaldo)"
            }
        }
        val mepValue = mep ?: throw RatesParseException("No se encontró el dólar MEP.")
        return ArsQuote(
            oficial = parsed.oficialVenta,
            tarjeta = parsed.tarjetaVenta,
            mep = mepValue,
            mepBadge = mepBadge,
            source = "DolarHoy.com",
            detail = "Dólar oficial y dólar tarjeta (venta): DolarHoy.com · $mepDetail",
        )
    }

    private fun fetchDolarHoyCl(): ClpQuote {
        val html = Http.get("https://www.dolarhoy.cl/")
        val value = RatesParser.parseDolarHoyCl(html)
            ?: throw RatesParseException("No se encontró el dólar en Chile en DolarHoy.cl.")
        return ClpQuote(value, "DolarHoy.cl", "Dólar en Chile: DolarHoy.cl")
    }

    private fun fetchMepDolarApi(): Double? {
        val body = Http.get("https://dolarapi.com/v1/dolares/bolsa", 5_000, 8_000)
        return RatesParser.parseDolarApiVenta(body)
    }

    private suspend fun fetchArsFallback(): ArsQuote = coroutineScope {
        val oficialDeferred = async(Dispatchers.IO) {
            RatesParser.parseDolarApiVenta(Http.get("https://dolarapi.com/v1/dolares/oficial", 5_000, 8_000))
                ?: throw IOException("Sin dólar oficial de respaldo")
        }
        val tarjetaDeferred = async(Dispatchers.IO) {
            RatesParser.parseDolarApiVenta(Http.get("https://dolarapi.com/v1/dolares/tarjeta", 5_000, 8_000))
                ?: throw IOException("Sin dólar tarjeta de respaldo")
        }
        val mepDeferred = async(Dispatchers.IO) {
            RatesParser.parseDolarApiVenta(Http.get("https://dolarapi.com/v1/dolares/bolsa", 5_000, 8_000))
                ?: throw IOException("Sin dólar MEP de respaldo")
        }
        try {
            ArsQuote(
                oficial = oficialDeferred.await(),
                tarjeta = tarjetaDeferred.await(),
                mep = mepDeferred.await(),
                mepBadge = "Mercado · DolarAPI",
                source = "DolarAPI",
                detail = "Dólar oficial, dólar tarjeta y dólar MEP (venta): DolarAPI (respaldo de DolarHoy)",
            )
        } catch (t: Throwable) {
            throw IOException("No se pudieron obtener las cotizaciones argentinas.", t)
        }
    }

    private fun fetchClpFallback(): ClpQuote {
        // Respaldo 1: dólar observado de Chile (mindicador.cl).
        runCatching {
            val v = RatesParser.parseMindicadorDolar(Http.get("https://mindicador.cl/api/dolar", 5_000, 8_000))
            if (v != null) return ClpQuote(v, "mindicador.cl", "Dólar en Chile: mindicador.cl (respaldo)")
        }
        // Respaldo 2: tipo de cambio internacional.
        runCatching {
            val v = RatesParser.parseErApiClp(Http.get("https://open.er-api.com/v6/latest/USD", 5_000, 8_000))
            if (v != null) return ClpQuote(v, "open.er-api.com", "Dólar en Chile: open.er-api.com (respaldo)")
        }
        throw IOException("No se pudo obtener el dólar en Chile.")
    }

    private fun friendlyError(t: Throwable): String = when (t) {
        is RatesParseException -> t.message ?: "Las cotizaciones recibidas no son válidas."
        is IOException -> "Sin respuesta de los sitios de cotizaciones. Se mantienen los últimos valores."
        else -> "No se pudieron actualizar las cotizaciones. Se mantienen los últimos valores."
    }

    companion object {
        private const val PREFS = "rates_prefs"
        private const val KEY_SNAPSHOT = "snapshot_json"
        private const val KEY_LAST_SUCCESS = "last_success"
        private const val MEP_PREFS = "mep_prefs"
        private const val KEY_MEP_SETTINGS = "mep_settings_json"
        private const val MIN_REFRESH_GAP_MS = 45_000L
    }
}
