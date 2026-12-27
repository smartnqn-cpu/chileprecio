package com.angel.chileprecio.logic

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class Currency(val code: String) {
    CLP("CLP"),
    USD("USD"),
    ARS("ARS");

    companion object {
        fun fromCode(code: String?): Currency =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: CLP
    }
}

/**
 * Resultado de una conversión.
 *
 * Para entradas en CLP o USD se completan [clp], [usd], [arsTarjeta], [arsOficial] y [arsMep].
 * Para entradas en ARS el monto se interpreta de las tres formas posibles (dividiendo por el
 * dólar tarjeta, por el dólar oficial o por el dólar MEP) y se completan [clpTarjeta],
 * [clpOficial], [clpMep], [usdTarjeta], [usdOficial] y [usdMep].
 */
data class ConversionResult(
    val currency: Currency,
    val amount: Double,
    val clp: Double? = null,
    val usd: Double? = null,
    val arsTarjeta: Double? = null,
    val arsOficial: Double? = null,
    val arsMep: Double? = null,
    val clpTarjeta: Double? = null,
    val clpOficial: Double? = null,
    val clpMep: Double? = null,
    val usdTarjeta: Double? = null,
    val usdOficial: Double? = null,
    val usdMep: Double? = null,
) {
    val isArsInput: Boolean get() = currency == Currency.ARS
}

object ConversionEngine {

    fun convert(amount: Double, currency: Currency, rates: RatesView): ConversionResult {
        require(amount >= 0.0 && !amount.isNaN() && !amount.isInfinite()) { "Monto inválido" }
        require(
            rates.usdClp > 0.0 && rates.usdOficial > 0.0 &&
                rates.usdTarjeta > 0.0 && rates.usdMep > 0.0
        ) { "Cotizaciones inválidas" }

        return when (currency) {
            Currency.CLP -> {
                val usd = amount / rates.usdClp
                ConversionResult(
                    currency = currency,
                    amount = amount,
                    clp = amount,
                    usd = usd,
                    arsTarjeta = usd * rates.usdTarjeta,
                    arsOficial = usd * rates.usdOficial,
                    arsMep = usd * rates.usdMep,
                )
            }

            Currency.USD -> {
                ConversionResult(
                    currency = currency,
                    amount = amount,
                    clp = amount * rates.usdClp,
                    usd = amount,
                    arsTarjeta = amount * rates.usdTarjeta,
                    arsOficial = amount * rates.usdOficial,
                    arsMep = amount * rates.usdMep,
                )
            }

            Currency.ARS -> {
                val usdTarjeta = amount / rates.usdTarjeta
                val usdOficial = amount / rates.usdOficial
                val usdMep = amount / rates.usdMep
                ConversionResult(
                    currency = currency,
                    amount = amount,
                    clpTarjeta = usdTarjeta * rates.usdClp,
                    clpOficial = usdOficial * rates.usdClp,
                    clpMep = usdMep * rates.usdClp,
                    usdTarjeta = usdTarjeta,
                    usdOficial = usdOficial,
                    usdMep = usdMep,
                )
            }
        }
    }
}

/** Interfaz mínima de cotizaciones que necesita el motor de conversión. */
interface RatesView {
    val usdClp: Double
    val usdOficial: Double
    val usdTarjeta: Double
    val usdMep: Double
}

object Fmt {
    private val dateTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("es", "AR")) }
    private val dateFmt = ThreadLocal.withInitial { SimpleDateFormat("dd/MM/yyyy", Locale("es", "AR")) }
    private val timeFmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale("es", "AR")) }
    private val dayMonthFmt = ThreadLocal.withInitial { SimpleDateFormat("dd/MM", Locale("es", "AR")) }

    /** Formatea con separador de miles "." y decimal "," sin depender del ICU del dispositivo. */
    fun number(value: Double, decimals: Int): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        val rounded = BigDecimal.valueOf(value).setScale(decimals.coerceAtLeast(0), RoundingMode.HALF_UP)
        val negative = rounded.signum() < 0
        val plain = rounded.abs().toPlainString()
        val intPart = plain.substringBefore('.')
        val fracPart = plain.substringAfter('.', "")
        val grouped = buildString {
            for ((index, ch) in intPart.withIndex()) {
                if (index > 0 && (intPart.length - index) % 3 == 0) append('.')
                append(ch)
            }
        }
        val body = if (decimals > 0) "$grouped,$fracPart" else grouped
        return if (negative && rounded.signum() != 0) "-$body" else body
    }

    fun decimalsFor(value: Double, currency: Currency): Int = when (currency) {
        Currency.CLP, Currency.ARS -> 0
        Currency.USD -> if (value != 0.0 && kotlin.math.abs(value) < 0.01) 4 else 2
    }

    fun money(value: Double?, currency: Currency, decimals: Int? = null, withCode: Boolean = true): String {
        if (value == null) return "—"
        val dec = decimals ?: decimalsFor(value, currency)
        val num = number(value, dec)
        return if (withCode) "${currency.code} $num" else "$$num"
    }

    fun rate(value: Double?, decimals: Int = 2): String {
        if (value == null) return "—"
        return "$" + number(value, decimals)
    }

    fun signed(value: Double, decimals: Int = 0): String {
        val prefix = if (value >= 0) "+" else "−"
        return prefix + number(kotlin.math.abs(value), decimals)
    }

    fun dateTime(epochMs: Long): String = dateTimeFmt.get()!!.format(Date(epochMs))
    fun date(epochMs: Long): String = dateFmt.get()!!.format(Date(epochMs))
    fun time(epochMs: Long): String = timeFmt.get()!!.format(Date(epochMs))
    fun dayMonth(epochMs: Long): String = dayMonthFmt.get()!!.format(Date(epochMs))

    fun relative(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return "sin actualizar"
        val diff = (now - epochMs).coerceAtLeast(0L)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
        return when {
            minutes < 1 -> "recién"
            minutes < 60 -> "hace $minutes min"
            minutes < 24 * 60 -> "hace ${minutes / 60} h"
            minutes < 7 * 24 * 60 -> "hace ${minutes / (24 * 60)} d"
            else -> date(epochMs)
        }
    }

    fun coords(lat: Double, lng: Double): String =
        String.format(Locale.US, "%.5f, %.5f", lat, lng)

    fun shortCode(code: String, max: Int = 22): String =
        if (code.length <= max) code else code.take(max - 1) + "…"
}
