package com.angel.chileprecio.data

import com.angel.chileprecio.logic.RatesView
import org.json.JSONObject

data class RatesSnapshot(
    override val usdClp: Double,
    override val usdOficial: Double,
    override val usdTarjeta: Double,
    /** Cotización MEP de mercado (venta) obtenida de DolarHoy o DolarAPI. */
    val usdMepMercado: Double,
    /** Etiqueta corta de la fuente del MEP de mercado, por ejemplo "Mercado · DolarHoy". */
    val mepMercadoSource: String = "Mercado · DolarHoy",
    /** Si el usuario cargó el valor MEP que ve en su banco, se usa este en lugar del de mercado. */
    val mepManual: Double? = null,
    /** Nombre del banco cuyo valor MEP se cargó a mano (por ejemplo "Santander"). */
    val mepManualBank: String? = null,
    val fetchedAt: Long,
    val source: String,
    val sourceDetail: String,
    val isReference: Boolean = false,
) : RatesView {

    /** Valor MEP efectivo usado en las conversiones. */
    override val usdMep: Double get() = mepManual ?: usdMepMercado

    val isMepManual: Boolean get() = mepManual != null

    /** Texto para mostrar de dónde sale el MEP efectivo. */
    val mepSource: String
        get() = if (isMepManual) {
            "${mepManualBank?.trim()?.takeIf { it.isNotEmpty() } ?: "Santander"} (manual)"
        } else {
            mepMercadoSource
        }

    fun isValid(): Boolean =
        usdClp in 100.0..10_000.0 &&
            usdOficial in 100.0..1_000_000.0 &&
            usdTarjeta in 100.0..2_000_000.0 &&
            usdMepMercado in 100.0..1_000_000.0 &&
            (mepManual == null || mepManual in 100.0..1_000_000.0) &&
            usdTarjeta >= usdOficial * 0.9 &&
            usdTarjeta <= usdOficial * 3.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("usdClp", usdClp)
        put("usdOficial", usdOficial)
        put("usdTarjeta", usdTarjeta)
        put("usdMepMercado", usdMepMercado)
        put("mepMercadoSource", mepMercadoSource)
        put("mepManual", mepManual ?: JSONObject.NULL)
        put("mepManualBank", mepManualBank ?: JSONObject.NULL)
        put("fetchedAt", fetchedAt)
        put("source", source)
        put("sourceDetail", sourceDetail)
        put("isReference", isReference)
    }

    companion object {
        /**
         * Valores de referencia precargados para poder usar la app sin internet la primera vez.
         * Se reemplazan automáticamente apenas haya una actualización exitosa.
         */
        fun reference(): RatesSnapshot = RatesSnapshot(
            usdClp = 1017.05,
            usdOficial = 1655.0,
            usdTarjeta = 2151.5,
            usdMepMercado = 1928.8,
            mepMercadoSource = "Mercado · DolarHoy",
            mepManual = null,
            fetchedAt = 0L,
            source = "Referencia",
            sourceDetail = "Valores de referencia precargados (DolarHoy.com / DolarHoy.cl, 27/12/2026). Se actualizan solos al conectarte a Wi-Fi.",
            isReference = true,
        )

        fun fromJson(json: JSONObject): RatesSnapshot = RatesSnapshot(
            usdClp = json.getDouble("usdClp"),
            usdOficial = json.getDouble("usdOficial"),
            usdTarjeta = json.getDouble("usdTarjeta"),
            usdMepMercado = if (json.has("usdMepMercado")) json.optDouble("usdMepMercado", Double.NaN) else Double.NaN,
            mepMercadoSource = json.optString("mepMercadoSource", "Mercado · DolarHoy"),
            mepManual = if (json.has("mepManual") && !json.isNull("mepManual")) {
                json.optDouble("mepManual").takeIf { it.isFinite() }
            } else null,
            mepManualBank = if (json.has("mepManualBank") && !json.isNull("mepManualBank")) {
                json.optString("mepManualBank").takeIf { it.isNotBlank() }
            } else null,
            fetchedAt = json.optLong("fetchedAt", 0L),
            source = json.optString("source", "DolarHoy"),
            sourceDetail = json.optString("sourceDetail", ""),
            isReference = json.optBoolean("isReference", false),
        )
    }
}

data class RatesState(
    val snapshot: RatesSnapshot,
    val loading: Boolean = false,
    val lastError: String? = null,
)

data class DolarHoyAr(
    val oficialVenta: Double,
    val tarjetaVenta: Double,
    val mepVenta: Double? = null,
)

class RatesParseException(message: String) : Exception(message)
