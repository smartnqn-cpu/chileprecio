package com.angel.chileprecio.data

import com.angel.chileprecio.logic.ConversionResult
import com.angel.chileprecio.logic.Currency

object LogSource {
    const val MANUAL = "manual"
    const val SCAN_QR = "escaneo_qr"
    const val SCAN_BARCODE = "escaneo_barras"
    const val PHOTO = "foto_ocr"

    fun label(source: String): String = when (source) {
        SCAN_QR -> "Escaneo QR"
        SCAN_BARCODE -> "Escaneo código"
        PHOTO -> "Foto (OCR)"
        else -> "Manual"
    }

    /** Consultas que no son manuales (escaneo o lectura de una foto). */
    fun isScan(source: String): Boolean = source != MANUAL

    fun isCameraScan(source: String): Boolean = source == SCAN_QR || source == SCAN_BARCODE
}

object LocationStatus {
    const val PENDING = "pendiente"        // Tiene coordenadas, falta el nombre del lugar.
    const val RESOLVED = "resuelto"        // Lugar y dirección identificados.
    const val NOT_FOUND = "sin_resultado"  // Se consultó al geocodificador y no devolvió dirección.
    const val NO_PERMISSION = "sin_permiso" // El usuario no dio permiso de ubicación.
    const val NO_SIGNAL = "sin_senal"      // Había permiso pero no se obtuvo una ubicación.

    fun label(status: String): String = when (status) {
        RESOLVED -> "Lugar identificado"
        PENDING -> "Buscando lugar con Wi-Fi"
        NOT_FOUND -> "Sin dirección (solo coordenadas)"
        NO_PERMISSION -> "Sin ubicación (permiso denegado)"
        NO_SIGNAL -> "Sin ubicación (sin señal GPS)"
        else -> "Sin ubicación"
    }

    fun pendingLabel(status: String): String = when (status) {
        PENDING -> "Se buscará el lugar al conectarse a Wi-Fi"
        NOT_FOUND -> "No se encontró una dirección para estas coordenadas"
        NO_PERMISSION -> "Activá la ubicación para registrar el lugar"
        NO_SIGNAL -> "No se obtuvo señal de ubicación al guardar"
        else -> "Sin ubicación"
    }
}

data class PriceLog(
    val id: Long = 0L,
    val createdAt: Long,
    val source: String,
    /** Marcada por el usuario como finalmente comprada. */
    val purchased: Boolean = false,
    val inputCurrency: Currency,
    val inputAmount: Double,
    val clp: Double?,
    val usd: Double?,
    val arsTarjeta: Double?,
    val arsOficial: Double?,
    val arsMep: Double?,
    val clpTarjeta: Double?,
    val clpOficial: Double?,
    val clpMep: Double?,
    val usdTarjeta: Double?,
    val usdOficial: Double?,
    val usdMep: Double?,
    val rateUsdClp: Double,
    val rateOficial: Double,
    val rateTarjeta: Double,
    val rateMep: Double,
    val mepSource: String?,
    val ratesFetchedAt: Long,
    val ratesSource: String,
    val barcodeRaw: String?,
    val barcodeFormat: String?,
    val lat: Double?,
    val lng: Double?,
    val accuracy: Float?,
    val locationTime: Long?,
    val placeName: String?,
    val placeAddress: String?,
    val geocodedAt: Long?,
    val locationStatus: String,
) {
    val hasCoordinates: Boolean get() = lat != null && lng != null

    companion object {
        fun fromConversion(
            createdAt: Long,
            source: String,
            conversion: ConversionResult,
            rates: RatesSnapshot,
            barcodeRaw: String?,
            barcodeFormat: String?,
            lat: Double?,
            lng: Double?,
            accuracy: Float?,
            locationTime: Long?,
            locationStatus: String,
        ): PriceLog = PriceLog(
            createdAt = createdAt,
            source = source,
            purchased = false,
            inputCurrency = conversion.currency,
            inputAmount = conversion.amount,
            clp = conversion.clp,
            usd = conversion.usd,
            arsTarjeta = conversion.arsTarjeta,
            arsOficial = conversion.arsOficial,
            arsMep = conversion.arsMep,
            clpTarjeta = conversion.clpTarjeta,
            clpOficial = conversion.clpOficial,
            clpMep = conversion.clpMep,
            usdTarjeta = conversion.usdTarjeta,
            usdOficial = conversion.usdOficial,
            usdMep = conversion.usdMep,
            rateUsdClp = rates.usdClp,
            rateOficial = rates.usdOficial,
            rateTarjeta = rates.usdTarjeta,
            rateMep = rates.usdMep,
            mepSource = rates.mepSource,
            ratesFetchedAt = rates.fetchedAt,
            ratesSource = rates.source,
            barcodeRaw = barcodeRaw,
            barcodeFormat = barcodeFormat,
            lat = lat,
            lng = lng,
            accuracy = accuracy,
            locationTime = locationTime,
            placeName = null,
            placeAddress = null,
            geocodedAt = null,
            locationStatus = locationStatus,
        )
    }
}

/** Texto principal y secundario para mostrar una consulta en la lista y en la vista previa. */
fun PriceLog.summaryMain(): String = when {
    inputCurrency == Currency.ARS -> {
        val clp = clpTarjeta ?: clpOficial ?: 0.0
        "≈ ${com.angel.chileprecio.logic.Fmt.money(clp, Currency.CLP)}"
    }

    else -> "${com.angel.chileprecio.logic.Fmt.money(arsTarjeta, Currency.ARS)} con tarjeta"
}

fun PriceLog.summarySecondary(): String = when {
    inputCurrency == Currency.ARS -> {
        val viaOficial = com.angel.chileprecio.logic.Fmt.money(clpOficial, Currency.CLP)
        val viaMep = com.angel.chileprecio.logic.Fmt.money(clpMep, Currency.CLP)
        "Pagando con tarjeta · Oficial: $viaOficial · MEP: $viaMep"
    }

    else -> "${com.angel.chileprecio.logic.Fmt.money(arsOficial, Currency.ARS)} al oficial · ${com.angel.chileprecio.logic.Fmt.money(arsMep, Currency.ARS)} MEP · ${com.angel.chileprecio.logic.Fmt.money(usd, Currency.USD)}"
}
