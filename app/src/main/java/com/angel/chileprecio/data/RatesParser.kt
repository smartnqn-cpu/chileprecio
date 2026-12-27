package com.angel.chileprecio.data

import com.angel.chileprecio.logic.PriceParser
import org.json.JSONObject
import org.jsoup.Jsoup
import java.text.Normalizer

/**
 * Funciones puras de lectura de cotizaciones. Se testean con páginas reales de DolarHoy.
 */
object RatesParser {

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .trim()

    /**
     * Lee de la portada de dolarhoy.com la venta del Dólar Oficial y del Dólar Tarjeta.
     */
    fun parseDolarHoyAr(html: String): DolarHoyAr? {
        var oficial: Double? = null
        var tarjeta: Double? = null
        var mep: Double? = null

        runCatching {
            val doc = Jsoup.parse(html)
            for (row in doc.select("div.cotizaciones__fila-principal")) {
                val title = normalize(row.selectFirst("div.title")?.text().orEmpty())
                if (title.isEmpty()) continue
                val ventaText = row.selectFirst("div.venta div.val")?.text()
                    ?: row.selectFirst("div.venta")?.text()
                    ?: continue
                val value = PriceParser.parseLocaleNumber(ventaText) ?: continue
                if (value <= 0.0) continue
                when {
                    title.startsWith("dolar oficial") -> if (oficial == null) oficial = value
                    title.startsWith("dolar tarjeta") -> if (tarjeta == null) tarjeta = value
                    title.startsWith("dolar mep") -> if (mep == null) mep = value
                }
            }
        }

        // Respaldo por expresiones regulares si cambia levemente la estructura HTML.
        if (oficial == null) {
            val m = Regex(
                "D[oó]lar\\s+Oficial[\\s\\S]{0,2500}?class=\"venta\"[\\s\\S]{0,400}?class=\"val\">\\s*\\$?\\s*([0-9.,]+)",
                RegexOption.IGNORE_CASE
            ).find(html)
            oficial = m?.groupValues?.get(1)?.let { PriceParser.parseLocaleNumber(it) }
        }
        if (tarjeta == null) {
            val m = Regex(
                "D[oó]lar\\s+Tarjeta[\\s\\S]{0,2500}?class=\"venta\"[\\s\\S]{0,400}?class=\"val\">\\s*\\$?\\s*([0-9.,]+)",
                RegexOption.IGNORE_CASE
            ).find(html)
            tarjeta = m?.groupValues?.get(1)?.let { PriceParser.parseLocaleNumber(it) }
        }
        if (mep == null) {
            val m = Regex(
                "D[oó]lar\\s+MEP[\\s\\S]{0,2500}?class=\"venta\"[\\s\\S]{0,400}?class=\"val\">\\s*\\$?\\s*([0-9.,]+)",
                RegexOption.IGNORE_CASE
            ).find(html)
            mep = m?.groupValues?.get(1)?.let { PriceParser.parseLocaleNumber(it) }
        }

        val o = oficial ?: return null
        val t = tarjeta ?: return null
        if (o <= 0.0 || t <= 0.0) return null
        return DolarHoyAr(o, t, mep?.takeIf { it > 0.0 })
    }

    /**
     * Lee de dolarhoy.cl el valor "1 Dólar = 1.017,05 Pesos".
     */
    fun parseDolarHoyCl(html: String): Double? {
        runCatching {
            val doc = Jsoup.parse(html)
            val candidates = listOfNotNull(
                doc.selectFirst("#valor_uf")?.text(),
                doc.selectFirst(".vl-dolar")?.text(),
                doc.selectFirst("#caja1")?.`val`(),
            )
            val pesosRegex = Regex("([0-9]{1,3}(?:\\.[0-9]{3})+(?:,[0-9]{1,2})?|[0-9]+(?:,[0-9]{1,2})?)\\s*Pesos", RegexOption.IGNORE_CASE)
            for (c in candidates) {
                val m = pesosRegex.find(c) ?: continue
                val v = PriceParser.parseLocaleNumber(m.groupValues[1]) ?: continue
                if (v > 0.0) return v
            }
            // Último recurso: buscar la primera aparición de "1 Dólar ... Pesos" en el texto plano.
            val text = doc.text()
            val idx = text.indexOf("Dólar en Chile", ignoreCase = true)
            val haystack = if (idx >= 0) text.substring(idx) else text
            val m = Regex("([0-9]{1,3}(?:\\.[0-9]{3})+(?:,[0-9]{1,2})?)\\s*Pesos", RegexOption.IGNORE_CASE).find(haystack)
            if (m != null) return PriceParser.parseLocaleNumber(m.groupValues[1])
        }
        // Respaldo directo sobre el HTML.
        val m = Regex(
            "id=[\"']valor_uf[\"'][^>]*>\\s*([0-9]{1,3}(?:\\.[0-9]{3})+(?:,[0-9]{1,2})?)\\s*Pesos",
            RegexOption.IGNORE_CASE
        ).find(html)
        return m?.groupValues?.get(1)?.let { PriceParser.parseLocaleNumber(it) }
    }

    /** DolarAPI (respaldo): {"compra":1605,"venta":1655,...} */
    fun parseDolarApiVenta(json: String): Double? {
        return runCatching {
            val obj = JSONObject(json)
            val v = when {
                obj.has("venta") -> obj.optDouble("venta")
                obj.has("compra") -> obj.optDouble("compra")
                else -> Double.NaN
            }
            v.takeIf { it.isFinite() && it > 0.0 }
        }.getOrNull()
    }

    /** mindicador.cl (respaldo): {"serie":[{"fecha":"...","valor":1017.05}, ...]} */
    fun parseMindicadorDolar(json: String): Double? {
        return runCatching {
            val serie = JSONObject(json).optJSONArray("serie") ?: return null
            if (serie.length() == 0) return null
            val v = serie.getJSONObject(0).optDouble("valor")
            v.takeIf { it.isFinite() && it > 0.0 }
        }.getOrNull()
    }

    /** open.er-api.com (último respaldo): {"result":"success","rates":{"CLP":...}} */
    fun parseErApiClp(json: String): Double? {
        return runCatching {
            val obj = JSONObject(json)
            if (!obj.optString("result").equals("success", ignoreCase = true)) return null
            val v = obj.optJSONObject("rates")?.optDouble("CLP") ?: return null
            v.takeIf { it.isFinite() && it > 0.0 }
        }.getOrNull()
    }

    fun validate(snapshot: RatesSnapshot) {
        if (!snapshot.isValid()) {
            throw RatesParseException("Las cotizaciones recibidas no parecen válidas.")
        }
    }
}
