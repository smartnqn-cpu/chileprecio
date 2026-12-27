package com.angel.chileprecio.data

import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Genera la planilla CSV del registro. Usa ";" como separador y coma decimal para que Excel
 * en español y Google Sheets la abran directamente en columnas.
 */
object CsvBuilder {

    private val dateTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale("es", "AR")) }

    val HEADER = listOf(
        "ID",
        "Fecha y hora",
        "Origen",
        "Comprada",
        "Monto ingresado",
        "Moneda",
        "CLP",
        "USD",
        "ARS con dolar tarjeta",
        "ARS con dolar oficial",
        "ARS con dolar MEP",
        "CLP equivalente desde ARS (via tarjeta)",
        "CLP equivalente desde ARS (via oficial)",
        "CLP equivalente desde ARS (via MEP)",
        "USD equivalente desde ARS (via tarjeta)",
        "USD equivalente desde ARS (via oficial)",
        "USD equivalente desde ARS (via MEP)",
        "USD/CLP",
        "Dolar oficial (ARS)",
        "Dolar tarjeta (ARS)",
        "Dolar MEP (ARS)",
        "Fuente dolar MEP",
        "Cotizaciones actualizadas",
        "Fuente de cotizaciones",
        "Codigo escaneado",
        "Formato del codigo",
        "Latitud",
        "Longitud",
        "Precision (m)",
        "Lugar",
        "Direccion",
        "Ubicacion geocodificada",
        "Estado de ubicacion",
        "Enlace al mapa",
    )

    fun build(logs: List<PriceLog>): String {
        val sb = StringBuilder()
        sb.append(HEADER.joinToString(";") { escapeText(it) }).append("\r\n")
        for (log in logs) {
            val row = ArrayList<String>(HEADER.size)
            row.add(log.id.toString())
            row.add(escapeText(dateTimeFmt.get()!!.format(java.util.Date(log.createdAt))))
            row.add(escapeText(LogSource.label(log.source)))
            row.add(escapeText(if (log.purchased) "Sí" else "No"))
            row.add(num(log.inputAmount, 2))
            row.add(log.inputCurrency.code)
            row.add(num(log.clp, 2))
            row.add(num(log.usd, 2))
            row.add(num(log.arsTarjeta, 2))
            row.add(num(log.arsOficial, 2))
            row.add(num(log.arsMep, 2))
            row.add(num(log.clpTarjeta, 2))
            row.add(num(log.clpOficial, 2))
            row.add(num(log.clpMep, 2))
            row.add(num(log.usdTarjeta, 2))
            row.add(num(log.usdOficial, 2))
            row.add(num(log.usdMep, 2))
            row.add(num(log.rateUsdClp, 2))
            row.add(num(log.rateOficial, 2))
            row.add(num(log.rateTarjeta, 2))
            row.add(num(log.rateMep.takeIf { it > 0.0 }, 2))
            row.add(escapeOptional(log.mepSource))
            row.add(escapeText(if (log.ratesFetchedAt > 0) Fmt.dateTime(log.ratesFetchedAt) else "Valores de referencia"))
            row.add(escapeText(log.ratesSource))
            row.add(escapeOptional(log.barcodeRaw))
            row.add(escapeOptional(log.barcodeFormat))
            row.add(num(log.lat, 5))
            row.add(num(log.lng, 5))
            row.add(num(log.accuracy?.toDouble(), 0))
            row.add(escapeOptional(log.placeName))
            row.add(escapeOptional(log.placeAddress))
            row.add(escapeText(if (log.geocodedAt != null && log.geocodedAt > 0) Fmt.dateTime(log.geocodedAt) else ""))
            row.add(escapeText(LocationStatus.label(log.locationStatus)))
            row.add(if (log.lat != null && log.lng != null) escapeText(mapLink(log.lat, log.lng)) else "")
            sb.append(row.joinToString(";")).append("\r\n")
        }
        return sb.toString()
    }

    private fun mapLink(lat: Double, lng: Double): String =
        String.format(Locale.US, "https://www.google.com/maps?q=%.6f,%.6f", lat, lng)

    /** Número sin separador de miles y con coma decimal; vacío si el valor es null. */
    fun num(value: Double?, decimals: Int): String {
        if (value == null || value.isNaN() || value.isInfinite()) return ""
        val rounded = BigDecimal.valueOf(value).setScale(decimals.coerceAtLeast(0), RoundingMode.HALF_UP)
        return rounded.toPlainString().replace('.', ',')
    }

    private fun escapeText(value: String): String {
        val safe = if (value.startsWith("=") || value.startsWith("+") || value.startsWith("-") || value.startsWith("@")) {
            "'$value"
        } else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private fun escapeOptional(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return escapeText(value)
    }

    /** Texto legible de una conversión para diálogos de detalle. */
    fun describeForDetail(log: PriceLog): String {
        val sb = StringBuilder()
        sb.append("Fecha: ").append(Fmt.dateTime(log.createdAt)).append('\n')
        sb.append("Origen: ").append(LogSource.label(log.source)).append('\n')
        sb.append("Estado: ").append(if (log.purchased) "Comprada" else "Solo consultada").append('\n')
        if (!log.barcodeRaw.isNullOrEmpty()) {
            sb.append("Código: ").append(log.barcodeRaw).append('\n')
            if (!log.barcodeFormat.isNullOrEmpty()) sb.append("Formato: ").append(log.barcodeFormat).append('\n')
        }
        sb.append('\n')
        if (log.inputCurrency == Currency.ARS) {
            val usdT = if (log.usdTarjeta != null) Fmt.money(log.usdTarjeta, Currency.USD) else "—"
            val usdO = if (log.usdOficial != null) Fmt.money(log.usdOficial, Currency.USD) else "—"
            sb.append("Monto ingresado: ").append(Fmt.money(log.inputAmount, Currency.ARS)).append('\n')
            sb.append("Con dólar tarjeta: ").append(Fmt.money(log.clpTarjeta, Currency.CLP)).append(" (").append(usdT).append(")\n")
            sb.append("Con dólar oficial: ").append(Fmt.money(log.clpOficial, Currency.CLP)).append(" (").append(usdO).append(")\n")
            if (log.clpMep != null) {
                sb.append("Con dólar MEP: ").append(Fmt.money(log.clpMep, Currency.CLP))
                    .append(" (").append(Fmt.money(log.usdMep, Currency.USD)).append(")\n")
            }
        } else {
            sb.append("Monto ingresado: ").append(Fmt.money(log.inputAmount, log.inputCurrency)).append('\n')
            sb.append("En dólares: ").append(Fmt.money(log.usd, Currency.USD)).append('\n')
            if (log.inputCurrency == Currency.USD) {
                sb.append("En pesos chilenos: ").append(Fmt.money(log.clp, Currency.CLP)).append('\n')
            }
            sb.append("Pagando con tarjeta: ").append(Fmt.money(log.arsTarjeta, Currency.ARS)).append('\n')
            sb.append("Al dólar oficial: ").append(Fmt.money(log.arsOficial, Currency.ARS)).append('\n')
            if (log.arsMep != null) {
                sb.append("Si pagás con dólar MEP: ").append(Fmt.money(log.arsMep, Currency.ARS)).append('\n')
            }
        }
        sb.append('\n')
        sb.append("Cotizaciones usadas\n")
        sb.append("  USD/CLP: ").append(Fmt.rate(log.rateUsdClp)).append('\n')
        sb.append("  Dólar oficial: ").append(Fmt.rate(log.rateOficial)).append('\n')
        sb.append("  Dólar tarjeta: ").append(Fmt.rate(log.rateTarjeta)).append('\n')
        if (log.rateMep > 0.0) {
            sb.append("  Dólar MEP: ").append(Fmt.rate(log.rateMep))
                .append(" (").append(log.mepSource ?: "Mercado").append(")\n")
        }
        val ratesDate = if (log.ratesFetchedAt > 0) Fmt.dateTime(log.ratesFetchedAt) else "valores de referencia"
        sb.append("  Actualizadas: ").append(ratesDate).append(" (").append(log.ratesSource).append(")\n")
        sb.append('\n')
        sb.append("Ubicación\n")
        if (log.lat != null && log.lng != null) {
            sb.append("  Coordenadas: ").append(Fmt.coords(log.lat, log.lng)).append('\n')
            if (log.accuracy != null) sb.append("  Precisión: ±").append(Fmt.number(log.accuracy.toDouble(), 0)).append(" m\n")
        }
        if (!log.placeName.isNullOrBlank()) sb.append("  Lugar: ").append(log.placeName).append('\n')
        if (!log.placeAddress.isNullOrBlank() && log.placeAddress != log.placeName) {
            sb.append("  Dirección: ").append(log.placeAddress).append('\n')
        }
        sb.append("  Estado: ").append(LocationStatus.label(log.locationStatus))
        return sb.toString()
    }
}
