package com.angel.chileprecio.data

import org.json.JSONObject
import java.util.Locale

/** Un banco (o la referencia de mercado) para el valor del dólar MEP. */
data class MepBank(
    val id: String,
    val name: String,
    /** Texto corto para el badge de la tarjeta MEP, por ejemplo "SANTANDER". */
    val badge: String,
)

/**
 * Catálogo de opciones de banco para el MEP.
 *
 * Los bancos muestran su cotización MEP dentro del home banking (detrás de usuario y contraseña),
 * así que la app no puede leerla automáticamente: el usuario elige su banco y carga el valor que
 * ve. Si no carga ninguno, se usa la referencia de mercado (DolarHoy / DolarAPI).
 */
object MepBanks {

    const val MARKET_ID = "mercado"
    const val OTHER_ID = "otro"
    const val OTHER_LABEL = "Otro banco…"
    const val OTHER_DEFAULT_NAME = "Otro banco"
    val VALUE_RANGE = 100.0..1_000_000.0

    val MARKET = MepBank(MARKET_ID, "Referencia de mercado", "MERCADO")

    val PRESETS: List<MepBank> = listOf(
        MepBank("santander", "Santander", "SANTANDER"),
        MepBank("galicia", "Galicia", "GALICIA"),
        MepBank("bbva", "BBVA", "BBVA"),
        MepBank("nacion", "Banco Nación", "NACIÓN"),
        MepBank("macro", "Banco Macro", "MACRO"),
        MepBank("icbc", "ICBC", "ICBC"),
        MepBank("provincia", "Banco Provincia", "PROVINCIA"),
        MepBank("ciudad", "Banco Ciudad", "CIUDAD"),
        MepBank("hsbc", "HSBC", "HSBC"),
        MepBank("credicoop", "Banco Credicoop", "CREDICOOP"),
        MepBank("supervielle", "Banco Supervielle", "SUPERVIELLE"),
        MepBank("hipotecario", "Banco Hipotecario", "HIPOTECARIO"),
        MepBank("patagonia", "Banco Patagonia", "PATAGONIA"),
        MepBank("bpn", "Banco Provincia del Neuquén (BPN)", "BPN"),
        MepBank("brubank", "Brubank", "BRUBANK"),
        MepBank("uala", "Ualá", "UALÁ"),
        MepBank("mercadopago", "Mercado Pago", "MERCADO PAGO"),
    )

    fun byId(id: String?): MepBank? = PRESETS.firstOrNull { it.id == id }

    fun isKnown(id: String?): Boolean =
        id == MARKET_ID || id == OTHER_ID || byId(id) != null

    /** Banco personalizado ("Otro banco…"): usa el nombre elegido por el usuario. */
    fun customBank(name: String?): MepBank {
        val clean = name?.trim().orEmpty().ifBlank { OTHER_DEFAULT_NAME }
        val badge = clean.uppercase(Locale("es", "AR")).take(18).trimEnd()
        return MepBank(OTHER_ID, clean, badge)
    }

    /** Etiquetas del desplegable, en orden: mercado, bancos predefinidos y "Otro banco…". */
    fun dropdownLabels(): List<String> =
        listOf(MARKET.name) + PRESETS.map { it.name } + OTHER_LABEL

    fun idForLabel(label: String?): String = when (label) {
        MARKET.name -> MARKET_ID
        OTHER_LABEL -> OTHER_ID
        else -> PRESETS.firstOrNull { it.name == label }?.id ?: MARKET_ID
    }

    fun labelFor(bank: MepBank): String = when (bank.id) {
        MARKET_ID -> MARKET.name
        OTHER_ID -> OTHER_LABEL
        else -> bank.name
    }
}

/**
 * Preferencia del usuario para el MEP:
 * - [activeBankId]: banco elegido (o [MepBanks.MARKET_ID] para la referencia de mercado).
 * - [customName]: nombre usado cuando se elige [MepBanks.OTHER_ID].
 * - [manualValues]: último valor MEP cargado para cada banco (ARS por USD), para recordarlo
 *   al volver a elegirlo.
 */
data class MepSettings(
    val activeBankId: String = MepBanks.MARKET_ID,
    val customName: String = "",
    val manualValues: Map<String, Double> = emptyMap(),
) {
    val isMarket: Boolean get() = activeBankId == MepBanks.MARKET_ID
    val isOther: Boolean get() = activeBankId == MepBanks.OTHER_ID

    fun activeBank(): MepBank = when (activeBankId) {
        MepBanks.MARKET_ID -> MepBanks.MARKET
        MepBanks.OTHER_ID -> MepBanks.customBank(customName)
        else -> MepBanks.byId(activeBankId) ?: MepBanks.MARKET
    }

    fun savedValue(bankId: String): Double? =
        manualValues[bankId]?.takeIf { it in MepBanks.VALUE_RANGE }

    /** Valor MEP manual del banco activo; null si no hay valor cargado o se usa el mercado. */
    fun manualValue(): Double? = if (isMarket) null else savedValue(activeBankId)

    val usesManual: Boolean get() = manualValue() != null

    fun toJson(): JSONObject = JSONObject().apply {
        put("activeBankId", activeBankId)
        put("customName", customName)
        put("manualValues", JSONObject().apply {
            manualValues.forEach { (id, value) -> put(id, value) }
        })
    }

    companion object {
        private const val KEY_ACTIVE = "activeBankId"
        private const val KEY_CUSTOM = "customName"
        private const val KEY_VALUES = "manualValues"

        fun fromJson(raw: String?): MepSettings? {
            if (raw.isNullOrBlank()) return null
            return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
        }

        fun fromJson(json: JSONObject): MepSettings {
            val rawId = json.optString(KEY_ACTIVE, MepBanks.MARKET_ID)
            val custom = json.optString(KEY_CUSTOM, "").trim()
            var id = if (MepBanks.isKnown(rawId)) rawId else MepBanks.MARKET_ID
            if (id == MepBanks.OTHER_ID && custom.isEmpty()) id = MepBanks.MARKET_ID

            val values = LinkedHashMap<String, Double>()
            val obj = json.optJSONObject(KEY_VALUES)
            if (obj != null) {
                for (key in obj.keys()) {
                    if (key == MepBanks.MARKET_ID) continue
                    if (key != MepBanks.OTHER_ID && MepBanks.byId(key) == null) continue
                    val value = obj.optDouble(key, Double.NaN)
                    if (value.isFinite() && value in MepBanks.VALUE_RANGE) values[key] = value
                }
            }
            return MepSettings(activeBankId = id, customName = custom, manualValues = values)
        }
    }
}
