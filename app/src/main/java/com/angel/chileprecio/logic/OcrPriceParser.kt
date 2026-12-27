package com.angel.chileprecio.logic

import java.text.Normalizer
import java.util.Locale

data class PriceCandidate(
    val amount: Double,
    val rawText: String,
    /** "Oferta", "Precio normal" o "Precio". */
    val tag: String,
    val score: Int,
)

/**
 * Extrae precios en pesos chilenos a partir del texto reconocido por OCR en una foto.
 *
 * Trabaja con "bloques" de líneas (como los devuelve ML Kit Text Recognition) para poder
 * usar el contexto: si el bloque dice OFERTA/PROMO, ese precio se prioriza; si dice
 * ANTES/NORMAL/REGULAR, se marca como precio normal y se ubica después.
 */
object OcrPriceParser {

    private const val MAX_PRICE = 100_000_000.0

    // $ 139.900 · $79.900 · S 79.900 · $ 79900 · $ 12,5 (con posibles confusiones O/0, l/1, S/5, B/8)
    private val explicitRegex = Regex(
        "(?i)(?:\\$|(?<!\\p{L})S(?=\\s*\\d))\\s*" +
            "([0-9OoIlSB]{1,3}(?:[.,][0-9OoIlSB]{3})+(?:,[0-9]{1,2})?|[0-9OoIlSB]{1,7}(?:,[0-9]{1,2})?)"
    )

    // 139.900 · 1.299.900 · 79,900 (sin símbolo de peso)
    private val groupedRegex = Regex(
        "(?<![0-9OoIlSB.,])" +
            "([0-9OoIlSB]{1,3}(?:\\.[0-9OoIlSB]{3})+(?:,[0-9]{1,2})?|[0-9OoIlSB]{1,3}(?:,[0-9OoIlSB]{3})+(?:\\.[0-9]{1,2})?)" +
            "(?![0-9OoIlSB.,])"
    )

    // Respaldo: precio sin separadores ni $ (79900). Solo se usa si no se encontró nada mejor.
    private val bareRegex = Regex("(?<![0-9.,])([0-9]{4,7})(?![0-9.,])")

    private val offerKeywords = listOf("OFERTA", "PROMO", "PROMOCION", "AHORA", "DCTO", "DESCUENTO", "POR SOLO", "LLEVA")
    private val normalKeywords = listOf("ANTES", "NORMAL", "REGULAR", "ORIGINAL", "HABITUAL")

    /** [blocks] es una lista de bloques; cada bloque es la lista de líneas detectadas. */
    fun extract(blocks: List<List<String>>): List<PriceCandidate> {
        val normalizedBlocks = blocks.map { block -> block.map { it.trim() }.filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        if (normalizedBlocks.isEmpty()) return emptyList()

        val candidates = LinkedHashMap<Long, PriceCandidate>()
        for (block in normalizedBlocks) {
            val blockText = normalizeUpper(block.joinToString(" "))
            val blockOffer = offerKeywords.any { blockText.contains(it) }
            val blockNormal = normalKeywords.any { blockText.contains(it) }

            for (line in block) {
                val lineText = normalizeUpper(line)
                val lineOffer = offerKeywords.any { lineText.contains(it) }
                val lineNormal = normalKeywords.any { lineText.contains(it) }

                val found = ArrayList<CandidateDraft>()

                for (match in explicitRegex.findAll(line)) {
                    val rawNumber = match.groupValues[1]
                    val value = parseOcrNumber(rawNumber) ?: continue
                    if (value <= 0.0 || value > MAX_PRICE) continue
                    val hasSymbol = line.substring(match.range.first, match.range.first + 1) == "$" ||
                        line.substring(match.range.first, match.range.first + 1).equals("S", ignoreCase = true)
                    var score = if (hasSymbol) 55 else 45
                    if (rawNumber.contains('.') || rawNumber.contains(',')) score += 10
                    found.add(CandidateDraft(value, line.trim(), score))
                }
                for (match in groupedRegex.findAll(line)) {
                    val rawNumber = match.groupValues[1]
                    val value = parseOcrNumber(rawNumber) ?: continue
                    if (value < 1_000.0 || value > MAX_PRICE) continue
                    found.add(CandidateDraft(value, line.trim(), 42))
                }

                for (draft in found) {
                    var score = draft.score
                    val tag = when {
                        lineOffer || blockOffer -> {
                            score += 45
                            "Oferta"
                        }

                        lineNormal || blockNormal -> {
                            score -= 15
                            "Precio normal"
                        }

                        else -> "Precio"
                    }
                    // Si el bloque está marcado como oferta pero la línea dice "antes", gana la línea.
                    val finalTag = when {
                        lineNormal && !lineOffer -> "Precio normal"
                        lineOffer -> "Oferta"
                        else -> tag
                    }
                    if (finalTag == "Precio normal") score = minOf(score, 35)
                    val candidate = PriceCandidate(
                        amount = draft.value,
                        rawText = draft.rawText.take(90),
                        tag = finalTag,
                        score = score,
                    )
                    val key = Math.round(candidate.amount * 100.0)
                    val previous = candidates[key]
                    if (previous == null || candidate.score > previous.score) candidates[key] = candidate
                }
            }
        }

        // Heurística global: en algunas fotos el cartel "OFERTA" queda en otro bloque distinto
        // al de los precios. Si ningún precio quedó marcado como oferta, el más bajo lo es.
        if (candidates.isNotEmpty() && candidates.values.none { it.tag == "Oferta" }) {
            val globalText = normalizedBlocks.joinToString(" ") { it.joinToString(" ") }
            val globalOffer = offerKeywords.any { globalText.contains(it) }
            val globalNormal = normalKeywords.any { globalText.contains(it) }
            if (globalOffer) {
                val lowestKey = candidates.keys.minOrNull()
                val lowest = lowestKey?.let { candidates[it] }
                if (lowest != null) {
                    candidates[lowestKey!!] = lowest.copy(tag = "Oferta", score = maxOf(lowest.score, 80))
                }
            }
            if (globalNormal && candidates.size >= 2) {
                val highestKey = candidates.keys.maxOrNull()
                val highest = highestKey?.let { candidates[it] }
                if (highest != null && highest.tag != "Oferta") {
                    candidates[highestKey!!] = highest.copy(tag = "Precio normal", score = minOf(highest.score, 35))
                }
            }
        }

        if (candidates.isEmpty()) {
            // Sin $ ni separadores: aceptar enteros de 4 a 7 dígitos como último recurso.
            for (block in normalizedBlocks) {
                val blockText = normalizeUpper(block.joinToString(" "))
                for (line in block) {
                    for (match in bareRegex.findAll(line)) {
                        val value = match.groupValues[1].toDoubleOrNull() ?: continue
                        if (value < 1_000.0 || value > 9_999_999.0) continue
                        val tag = when {
                            offerKeywords.any { normalizeUpper(line).contains(it) } || offerKeywords.any { blockText.contains(it) } -> "Oferta"
                            normalKeywords.any { normalizeUpper(line).contains(it) } || normalKeywords.any { blockText.contains(it) } -> "Precio normal"
                            else -> "Precio"
                        }
                        val candidate = PriceCandidate(value, line.trim().take(90), tag, if (tag == "Oferta") 35 else 20)
                        val key = Math.round(value * 100.0)
                        val previous = candidates[key]
                        if (previous == null || candidate.score > previous.score) candidates[key] = candidate
                    }
                }
            }
        }

        return candidates.values.sortedWith(
            compareByDescending<PriceCandidate> { it.tag == "Oferta" }
                .thenByDescending { it.score }
                .thenBy { it.amount }
        )
    }

    private data class CandidateDraft(val value: Double, val rawText: String, val score: Int)

    private fun normalizeToken(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                'O', 'o' -> append('0')
                'I', 'l', '|' -> append('1')
                'S', 's' -> append('5')
                'B' -> append('8')
                else -> append(ch)
            }
        }
    }

    private fun parseOcrNumber(raw: String): Double? {
        val normalized = normalizeToken(raw)
        val value = PriceParser.parseLocaleNumber(normalized) ?: return null
        return value.takeIf { it.isFinite() }
    }

    private fun normalizeUpper(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .uppercase(Locale.ROOT)
}
