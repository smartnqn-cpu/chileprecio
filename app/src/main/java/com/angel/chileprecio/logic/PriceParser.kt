package com.angel.chileprecio.logic

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

object BarcodeFormats {
    const val ALL_FORMATS = 0
    const val CODE_128 = 1
    const val CODE_39 = 2
    const val CODE_93 = 4
    const val CODABAR = 8
    const val DATA_MATRIX = 16
    const val EAN_13 = 32
    const val EAN_8 = 64
    const val ITF = 128
    const val QR_CODE = 256
    const val UPC_A = 512
    const val UPC_E = 1024
    const val PDF417 = 2048
    const val AZTEC = 4096

    /** Códigos de barras de producto: identifican un artículo, no contienen el precio. */
    val productFormats = setOf(CODE_128, CODE_39, CODE_93, CODABAR, EAN_13, EAN_8, ITF, UPC_A, UPC_E)
}

/**
 * Interpreta montos escritos por una persona (formato argentino/chileno) y extrae precios
 * desde el contenido de un código de barras o QR.
 */
object PriceParser {

    // Códigos de barras de producto: no contienen el precio, solo identifican el artículo.
    private val productFormats = BarcodeFormats.productFormats

    private val priceKeys = listOf(
        "total", "totalamount", "totalprice", "totalpagar", "totalapagar", "montototal", "montototalpagar",
        "amount", "amountdue", "monto", "precio", "price", "importe", "valor", "subtotal", "pagar"
    )

    private val keyValueRegex = Regex(
        "(?i)(?:total(?:\\s*(?:a\\s*pagar|pagar|final))?|monto(?:\\s*total)?|precio(?:\\s*(?:final|total))?|price|amount|importe|valor|subtotal|pagar)" +
            "\\s*[:=#]?\\s*(?:clp|ars|usd)?\\s*\\$?\\s*" +
            "([0-9]{1,3}(?:\\.[0-9]{3})+(?:,[0-9]{1,2})?|[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)"
    )

    private val currencyRegex = Regex(
        "(?i)(?:\\$|clp|ars|usd)\\s*" +
            "([0-9]{1,3}(?:\\.[0-9]{3})+(?:,[0-9]{1,2})?|[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)"
    )

    private val plainNumberRegex = Regex("^[$]?\\s*[0-9][0-9.,]*$")

    /**
     * Convierte un texto numérico a Double.
     *
     * - Con ambos separadores, el último es el decimal.
     * - Con un solo separador y exactamente 3 dígitos a la derecha se interpreta como miles
     *   (10.000 -> 10000; 12,990 -> 12990), salvo que [threeDecimalsAreThousands] sea false
     *   (se usa para montos en USD escritos con punto decimal).
     */
    fun parseLocaleNumber(raw: String?, threeDecimalsAreThousands: Boolean = true): Double? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s = s.replace("\u00A0", "").replace(" ", "")
        s = s.replace(Regex("[^0-9.,\\-]"), "")
        if (s.isEmpty() || s == "-" || s == "." || s == ",") return null
        val negative = s.startsWith("-")
        s = s.replace("-", "")
        if (s.isEmpty()) return null

        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val hasDot = lastDot >= 0
        val hasComma = lastComma >= 0

        val normalized: String = when {
            hasDot && hasComma -> {
                if (lastComma > lastDot) s.replace(".", "").replace(",", ".")
                else s.replace(",", "")
            }

            hasDot -> {
                val parts = s.split(".")
                when {
                    parts.size > 2 -> s.replace(".", "")
                    threeDecimalsAreThousands && parts[1].length == 3 && parts[0].isNotEmpty() &&
                        parts[0] != "0" && parts[0].length <= 3 -> parts[0] + parts[1]
                    else -> parts[0] + "." + parts[1]
                }
            }

            hasComma -> {
                val parts = s.split(",")
                when {
                    parts.size > 2 -> s.replace(",", "")
                    threeDecimalsAreThousands && parts[1].length == 3 && parts[0].isNotEmpty() &&
                        parts[0] != "0" && parts[0].length <= 3 -> parts[0] + parts[1]
                    else -> parts[0] + "." + parts[1]
                }
            }

            else -> s
        }
        if (normalized.isEmpty() || normalized == ".") return null
        val value = normalized.toDoubleOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return if (negative) -value else value
    }

    fun parseAmountInput(text: String?, currency: Currency): Double? =
        parseLocaleNumber(text, threeDecimalsAreThousands = currency != Currency.USD)

    private fun numericValue(value: Any?): Double? = when (value) {
        is Number -> value.toDouble().takeIf { it.isFinite() && it > 0.0 }
        is String -> {
            val t = value.trim()
            if (t.isEmpty() || t.none { it.isDigit() }) null
            else parseLocaleNumber(t)?.takeIf { it > 0.0 }
        }
        else -> null
    }

    private fun searchJson(node: Any?, depth: Int = 0): Double? {
        if (depth > 8) return null
        when (node) {
            is JSONObject -> {
                // Primero las claves de precio en este nivel, en orden de prioridad.
                for (key in priceKeys) {
                    val actual = node.keys().asSequence().firstOrNull { it.equals(key, ignoreCase = true) } ?: continue
                    numericValue(node.opt(actual))?.let { return it }
                }
                for (key in node.keys()) {
                    searchJson(node.opt(key), depth + 1)?.let { return it }
                }
            }

            is JSONArray -> {
                for (i in 0 until node.length()) {
                    searchJson(node.opt(i), depth + 1)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractFromText(text: String, format: Int, allowDecode: Boolean): Double? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        // 1) JSON (boletas electrónicas, APIs, etc.)
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val jsonPrice = runCatching { searchJson(org.json.JSONTokener(trimmed).nextValue()) }.getOrNull()
            if (jsonPrice != null && jsonPrice > 0.0) return jsonPrice
        }

        // 2) "total=12990", "PRECIO: $12.990", "monto=..." (también en parámetros de URL)
        keyValueRegex.find(trimmed)?.let { match ->
            parseLocaleNumber(match.groupValues[1])?.takeIf { it > 0.0 }?.let { return it }
        }

        // 3) Símbolos o códigos de moneda: "$12.990", "CLP 12990"
        currencyRegex.find(trimmed)?.let { match ->
            parseLocaleNumber(match.groupValues[1])?.takeIf { it > 0.0 }?.let { return it }
        }

        // 4) URL codificada (ej. total%3D12990)
        if (allowDecode && (trimmed.contains("%3D", true) || trimmed.contains("%26", true))) {
            val decoded = runCatching { URLDecoder.decode(trimmed, "UTF-8") }.getOrNull()
            if (decoded != null && decoded != trimmed) {
                extractFromText(decoded, format, allowDecode = false)?.let { return it }
            }
        }

        // 5) Número suelto (sin texto adicional)
        if (plainNumberRegex.matches(trimmed)) {
            val digits = trimmed.filter { it.isDigit() }
            if (digits.isEmpty()) return null
            if (format in productFormats) return null // EAN/UPC/Code128 sueltos = identificador de producto
            if (digits.length in 8..14) {
                // Un QR con solo 8-14 dígitos suele ser un código de producto (EAN/UPC/GTIN).
                if (digits.length == 13 && digits.startsWith("780")) return null
                if (digits.length == 12 || digits.length == 13 || digits.length == 14) return null
            }
            return parseLocaleNumber(trimmed)?.takeIf { it > 0.0 }
        }

        return null
    }

    /**
     * Devuelve el precio encontrado en el contenido del código o null si el código no incluye precio.
     * [format] usa las constantes de ML Kit Barcode.FORMAT_*.
     */
    fun extractPrice(raw: String, format: Int): Double? = extractFromText(raw, format, allowDecode = true)

    fun formatLabel(format: Int): String = when (format) {
        BarcodeFormats.CODE_128 -> "Código 128"
        BarcodeFormats.CODE_39 -> "Código 39"
        BarcodeFormats.CODE_93 -> "Código 93"
        BarcodeFormats.CODABAR -> "Codabar"
        BarcodeFormats.DATA_MATRIX -> "Data Matrix"
        BarcodeFormats.EAN_13 -> "EAN-13"
        BarcodeFormats.EAN_8 -> "EAN-8"
        BarcodeFormats.ITF -> "ITF"
        BarcodeFormats.QR_CODE -> "QR"
        BarcodeFormats.UPC_A -> "UPC-A"
        BarcodeFormats.UPC_E -> "UPC-E"
        BarcodeFormats.PDF417 -> "PDF417"
        BarcodeFormats.AZTEC -> "Aztec"
        else -> "Código"
    }

    fun isQrFormat(format: Int): Boolean = format == BarcodeFormats.QR_CODE

    fun isProductBarcode(raw: String, format: Int): Boolean {
        if (!plainNumberRegex.matches(raw.trim())) return false
        val digits = raw.filter { it.isDigit() }
        return format in productFormats && digits.length >= 8
    }

    fun typeLabel(format: Int): String = if (isQrFormat(format)) "QR" else "código de barras"
}
