package com.angel.chileprecio.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.angel.chileprecio.logic.Currency
import com.angel.chileprecio.logic.Fmt
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * Datos completos para el PDF de resumen de compras. El resumen del viaje ([summary]) es el
 * final; [temporarySummary] es solo la consulta temporal a demanda y no lo reemplaza.
 */
data class PurchaseReport(
    val generatedAt: Long,
    val trip: TripDates,
    val summary: PurchaseSummary,
    val totalLogs: Int,
    val purchasedOutsideTrip: Int,
    val temporaryStartDay: Long?,
    val temporaryEndDay: Long?,
    val temporarySummary: PurchaseSummary?,
    val temporaryLogsInRange: Int?,
    val rates: RatesSnapshot,
)

/**
 * Genera un PDF A4 en orientación vertical (595 × 842 puntos) con el resumen de compras.
 * No usa bibliotecas externas: dibuja el contenido con PdfDocument y lo comparte con FileProvider.
 */
object PurchasePdfExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842

    fun generate(context: Context, report: PurchaseReport): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(report.generatedAt))
        val file = File(dir, "resumen_compras_chileprecio_$stamp.pdf")
        val document = PdfDocument()
        try {
            val writer = PageWriter(document, report)
            writer.drawReport()
            FileOutputStream(file).use { out -> document.writeTo(out) }
        } finally {
            document.close()
        }
        return file
    }

    fun createShareIntent(context: Context, report: PurchaseReport): Result<Intent> = runCatching {
        val file = generate(context, report)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Resumen de compras de viaje · ChilePrecio")
            putExtra(
                Intent.EXTRA_TEXT,
                "Resumen de compras de viaje en PDF (vertical) generado con ChilePrecio: ${Fmt.money(report.summary.totalClp, Currency.CLP)} en ${report.summary.count} compra(s).",
            )
            clipData = ClipData.newRawUri("Resumen de compras", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(send, "Compartir resumen en PDF")
    }

    private fun dayLabel(epochDay: Long, pattern: String = "dd/MM/yyyy"): String =
        LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern(pattern, Locale("es", "AR")))

    private class PageWriter(private val doc: PdfDocument, private val report: PurchaseReport) {

        private val w = PAGE_WIDTH.toFloat()
        private val h = PAGE_HEIGHT.toFloat()
        private val m = 40f
        private val contentW = w - 2 * m
        private val bottomLimit = h - 52f

        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var pageNumber = 0
        private var y = 0f

        private val dateFmt = SimpleDateFormat("dd/MM/yyyy", Locale("es", "AR"))

        private fun paint(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT): Paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                textAlign = align
                typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            }

        private fun c(hex: String): Int = Color.parseColor(hex)

        private val navy = c("#0F1B2E")
        private val dark = c("#0F172A")
        private val gray = c("#64748B")
        private val slate = c("#334155")
        private val teal = c("#0F766E")
        private val tealLight = c("#99F6E4")
        private val blue = c("#1D4ED8")
        private val borderLight = c("#E2E8F0")

        fun drawReport() {
            startPage(first = true)
            drawPeriodHeader()
            drawSummaryCard()
            drawRatesNote()
            drawTemporarySection()
            drawItemsSection()
            finishPage()
        }

        private fun startPage(first: Boolean) {
            pageNumber++
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val p = doc.startPage(pageInfo)
            page = p
            val cv = p.canvas
            canvas = cv
            cv.drawColor(Color.WHITE)
            if (first) drawFirstHeader(cv) else drawContinuationHeader(cv)
            y = if (first) 86f else 58f
        }

        private fun finishPage() {
            val p = page ?: return
            val cv = canvas ?: return
            drawFooter(cv)
            doc.finishPage(p)
            page = null
            canvas = null
        }

        private fun newPage() {
            finishPage()
            startPage(first = false)
        }

        private fun ensureSpace(height: Float) {
            if (y + height > bottomLimit) newPage()
        }

        private fun drawFirstHeader(cv: Canvas) {
            cv.drawRect(0f, 0f, w, 62f, Paint().apply { color = navy })
            cv.drawCircle(48f, 31f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c("#0F766E") })
            cv.drawCircle(48f, 31f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                this.color = c("#2DD4BF")
            })
            cv.drawCircle(58f, 21f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c("#FBBF24") })
            cv.drawText("$", 48f, 36f, paint(15f, Color.WHITE, bold = true, align = Paint.Align.CENTER))
            cv.drawText("ChilePrecio", 70f, 31f, paint(19f, Color.WHITE, bold = true))
            cv.drawText("Resumen de compras de viaje", 70f, 47f, paint(10f, c("#99F6E4")))
            cv.drawText("Generado ${Fmt.dateTime(report.generatedAt)}", w - m, 32f, paint(8.5f, c("#C7D5E8"), align = Paint.Align.RIGHT))
            cv.drawText("Documento vertical · A4", w - m, 46f, paint(8f, c("#8FA5C2"), align = Paint.Align.RIGHT))
        }

        private fun drawContinuationHeader(cv: Canvas) {
            cv.drawRect(0f, 0f, w, 38f, Paint().apply { color = navy })
            cv.drawText("ChilePrecio", m, 24f, paint(12f, Color.WHITE, bold = true))
            cv.drawText("Resumen de compras de viaje (continuación)", w - m, 24f, paint(9f, tealLight, align = Paint.Align.RIGHT))
        }

        private fun drawFooter(cv: Canvas) {
            cv.drawLine(m, h - 34f, w - m, h - 34f, Paint().apply {
                color = borderLight
                strokeWidth = 0.7f
            })
            cv.drawText("ChilePrecio · Smart NQN · Resumen de compras de viaje", m, h - 21f, paint(7.8f, gray))
            cv.drawText("Página $pageNumber", w - m, h - 21f, paint(7.8f, gray, align = Paint.Align.RIGHT))
        }

        private fun drawPeriodHeader() {
            val cv = canvas ?: return
            cv.drawText("PERÍODO DEL VIAJE", m, y + 8f, paint(8.5f, teal, bold = true))
            val periodTitle = if (report.trip.isSet) {
                "${dayLabel(report.trip.startDay!!)} al ${dayLabel(report.trip.endDay!!)}"
            } else {
                "Sin fechas definidas (todas las compras)"
            }
            cv.drawText(periodTitle, m, y + 27f, paint(15f, dark, bold = true))
            cv.drawText(
                "${report.summary.count} compra(s) tildada(s) de ${report.totalLogs} consulta(s)",
                w - m, y + 9f, paint(8.8f, c("#475569"), align = Paint.Align.RIGHT),
            )
            y += 37f
            if (report.trip.isSet && report.purchasedOutsideTrip > 0) {
                cv.drawText(
                    "${report.purchasedOutsideTrip} compra(s) tildada(s) quedaron fuera del período y no se suman al total.",
                    m, y + 7f, paint(8.4f, c("#B45309")),
                )
                y += 15f
            }
            y += 8f
        }

        private fun drawSummaryCard() {
            val cv = canvas ?: return
            val top = y
            val cardH = 148f
            cv.drawRoundRect(RectF(m, top, w - m, top + cardH), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c("#EAFBF8") })
            cv.drawRoundRect(RectF(m, top, w - m, top + cardH), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = c("#99E6DA")
            })
            cv.drawText("TOTAL COMPRADO EN CHILE", m + 16f, top + 19f, paint(8.5f, teal, bold = true))
            cv.drawText(Fmt.money(report.summary.totalClp, Currency.CLP), m + 16f, top + 47f, paint(25f, dark, bold = true))
            cv.drawText(
                if (report.summary.count == 0) "Sin compras tildadas en el período"
                else "Incluye ${report.summary.count} compra(s) tildada(s)",
                w - m - 16f, top + 44f, paint(8.6f, c("#0F766E"), align = Paint.Align.RIGHT),
            )

            val gap = 8f
            val tileW = (contentW - 28f - gap) / 2f
            val tileH = 34f
            val leftX = m + 14f
            val rightX = leftX + tileW + gap
            val row1 = top + 58f
            val row2 = row1 + tileH + 8f
            val tiles = listOf(
                Triple("En dólares (USD)", Fmt.money(report.summary.totalUsd, Currency.USD), leftX to row1),
                Triple("Con tarjeta (ARS)", Fmt.money(report.summary.totalArsTarjeta, Currency.ARS), rightX to row1),
                Triple("Con dólar MEP (ARS)", Fmt.money(report.summary.totalArsMep, Currency.ARS), leftX to row2),
                Triple("Al dólar oficial (ARS)", Fmt.money(report.summary.totalArsOficial, Currency.ARS), rightX to row2),
            )
            for ((label, value, pos) in tiles) {
                val (x, ty) = pos
                cv.drawRoundRect(RectF(x, ty, x + tileW, ty + tileH), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                cv.drawRoundRect(RectF(x, ty, x + tileW, ty + tileH), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 0.6f
                    color = borderLight
                })
                cv.drawText(label, x + 8f, ty + 12.5f, paint(7.8f, gray))
                cv.drawText(value, x + 8f, ty + 27f, paint(11f, dark, bold = true))
            }
            y = top + cardH + 10f
        }

        private fun drawRatesNote() {
            val rates = report.rates
            val whenText = if (rates.isReference) "valores de referencia" else Fmt.dateTime(rates.fetchedAt)
            val text = "Conversiones calculadas con las cotizaciones del $whenText (${rates.source}): " +
                "USD/CLP ${Fmt.number(rates.usdClp, 2)} · tarjeta ${Fmt.rate(rates.usdTarjeta)} · " +
                "MEP ${Fmt.rate(rates.usdMep)} (${rates.mepSource}) · oficial ${Fmt.rate(rates.usdOficial)}. " +
                "Los valores en pesos argentinos son orientativos."
            val p = paint(8.1f, gray)
            for (line in wrap(text, p, contentW)) {
                ensureSpace(12f)
                canvas?.drawText(line, m, y + 8f, p)
                y += 11f
            }
            y += 8f
        }

        private fun drawTemporarySection() {
            val temp = report.temporarySummary ?: return
            val start = report.temporaryStartDay ?: return
            val end = report.temporaryEndDay ?: return
            val equiv = "USD ${Fmt.money(temp.totalUsd, Currency.USD, withCode = false)} · " +
                "Tarjeta ${Fmt.money(temp.totalArsTarjeta, Currency.ARS)} · " +
                "MEP ${Fmt.money(temp.totalArsMep, Currency.ARS)} · " +
                "Oficial ${Fmt.money(temp.totalArsOficial, Currency.ARS)}"
            val equivLines = wrap(equiv, paint(8.5f, slate), contentW - 28f)
            val cardH = 72f + equivLines.size * 11f + 10f
            ensureSpace(cardH + 12f)
            val cv = canvas ?: return
            val top = y
            cv.drawRoundRect(RectF(m, top, w - m, top + cardH), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c("#EEF4FF") })
            cv.drawRoundRect(RectF(m, top, w - m, top + cardH), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = c("#BFDBFE")
            })
            cv.drawText("SUMATORIA TEMPORAL CONSULTADA", m + 14f, top + 18f, paint(8.3f, blue, bold = true))
            cv.drawText("No modifica el resumen del viaje", w - m - 14f, top + 18f, paint(7.9f, gray, align = Paint.Align.RIGHT))
            cv.drawText("${dayLabel(start)} al ${dayLabel(end)}", m + 14f, top + 36f, paint(12.5f, dark, bold = true))
            val queries = report.temporaryLogsInRange?.let { " · $it consulta(s) en el período" } ?: ""
            cv.drawText(
                "${temp.count} compra(s) tildada(s)$queries · ${Fmt.money(temp.totalClp, Currency.CLP)}",
                m + 14f, top + 53f, paint(10.2f, c("#1E3A8A"), bold = true),
            )
            val ep = paint(8.5f, slate)
            var ty = top + 63f
            for (line in equivLines) {
                cv.drawText(line, m + 14f, ty + 8f, ep)
                ty += 11f
            }
            y = top + cardH + 12f
        }

        private fun drawItemsSection() {
            val cv = canvas ?: return
            ensureSpace(70f)
            cv.drawText("Detalle de compras del viaje", m, y + 13f, paint(13f, dark, bold = true))
            cv.drawText(
                "${report.summary.count} ítem(s)",
                w - m, y + 13f, paint(8.6f, gray, align = Paint.Align.RIGHT),
            )
            y += 22f
            drawTableHeader()
            if (report.summary.logs.isEmpty()) {
                val msg = "Todavía no tildaste ninguna consulta como comprada" +
                    (if (report.trip.isSet) " dentro del período del viaje." else ".") +
                    " Marcá la casilla «Comprada» en el registro para sumarla."
                val lines = wrap(msg, paint(9.2f, slate), contentW - 24f)
                val boxH = 14f + lines.size * 12f
                cv.drawRoundRect(RectF(m, y, w - m, y + boxH), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c("#F8FAFC") })
                var ty = y + 13f
                for (line in lines) {
                    cv.drawText(line, m + 12f, ty + 7f, paint(9.2f, slate))
                    ty += 12f
                }
                y += boxH + 10f
            } else {
                var index = 0
                for (log in report.summary.logs) {
                    val descPaint = paint(8.9f, dark)
                    val descLines = wrapEllipsis(itemDescription(log), descPaint, contentW - 64f - 96f, 2)
                    val rowH = maxOf(30f, 12f + descLines.size * 11.5f)
                    if (y + rowH > bottomLimit) {
                        newPage()
                        drawTableHeader()
                    }
                    val cvNow = canvas ?: break
                    if (index % 2 == 1) {
                        cvNow.drawRect(m, y, w - m, y + rowH, Paint().apply { color = c("#F8FAFC") })
                    }
                    cvNow.drawLine(m, y + rowH, w - m, y + rowH, Paint().apply {
                        color = borderLight
                        strokeWidth = 0.6f
                    })
                    cvNow.drawText(dateFmt.format(Date(log.createdAt)), m + 5f, y + 14f, paint(8.4f, slate))
                    var ly = y + 13f
                    for (line in descLines) {
                        cvNow.drawText(line, m + 68f, ly, descPaint)
                        ly += 11.5f
                    }
                    cvNow.drawText(
                        Fmt.money(PurchaseSummaryCalculator.priceInClp(log), Currency.CLP),
                        w - m - 5f, y + 14f, paint(9.6f, dark, bold = true, align = Paint.Align.RIGHT),
                    )
                    y += rowH
                    index++
                }
            }
            ensureSpace(34f)
            val note = if (report.trip.isSet) {
                "Solo se listan las compras tildadas dentro del período del viaje. Las consultas no tildadas no se suman."
            } else {
                "Se listan todas las compras tildadas. Definí fechas de viaje en la app si querés acotar el resumen a ese período."
            }
            val np = paint(8f, gray)
            for (line in wrap(note, np, contentW)) {
                ensureSpace(11f)
                canvas?.drawText(line, m, y + 8f, np)
                y += 10.5f
            }
        }

        private fun drawTableHeader() {
            val cv = canvas ?: return
            val top = y
            cv.drawRect(m, top, w - m, top + 22f, Paint().apply { color = navy })
            cv.drawText("Fecha", m + 5f, top + 14.5f, paint(8.4f, Color.WHITE, bold = true))
            cv.drawText("Lugar / origen / código", m + 68f, top + 14.5f, paint(8.4f, Color.WHITE, bold = true))
            cv.drawText("Monto CLP", w - m - 5f, top + 14.5f, paint(8.4f, Color.WHITE, bold = true, align = Paint.Align.RIGHT))
            y = top + 22f
        }

        private fun itemDescription(log: PriceLog): String {
            val place = when (log.locationStatus) {
                LocationStatus.RESOLVED -> log.placeName ?: log.placeAddress ?: "Lugar identificado"
                LocationStatus.PENDING -> "Lugar pendiente"
                LocationStatus.NOT_FOUND -> "Sin dirección"
                LocationStatus.NO_PERMISSION, LocationStatus.NO_SIGNAL -> "Sin ubicación"
                else -> "Sin ubicación"
            }
            val parts = ArrayList<String>()
            parts.add(place)
            parts.add(LogSource.label(log.source))
            if (!log.barcodeRaw.isNullOrBlank()) parts.add("Código ${log.barcodeRaw}")
            if (log.inputCurrency != Currency.CLP) {
                parts.add("Ingresado: ${Fmt.money(log.inputAmount, log.inputCurrency)}")
            }
            return parts.joinToString(" · ")
        }

        private fun wrap(text: String, p: Paint, maxWidth: Float): List<String> {
            if (text.isEmpty()) return listOf("")
            val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val lines = ArrayList<String>()
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (p.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) lines.add(current.toString())
                    var rest = word
                    while (p.measureText(rest) > maxWidth && rest.length > 1) {
                        var cut = rest.length - 1
                        while (cut > 1 && p.measureText(rest.substring(0, cut)) > maxWidth) cut--
                        lines.add(rest.substring(0, cut))
                        rest = rest.substring(cut)
                    }
                    current = StringBuilder(rest)
                }
            }
            if (current.isNotEmpty()) lines.add(current.toString())
            return if (lines.isEmpty()) listOf("") else lines
        }

        private fun wrapEllipsis(text: String, p: Paint, maxWidth: Float, maxLines: Int): List<String> {
            val lines = wrap(text, p, maxWidth)
            if (lines.size <= maxLines) return lines
            val result = lines.take(maxLines).toMutableList()
            var last = result.last()
            while (last.isNotEmpty() && p.measureText("$last…") > maxWidth) last = last.dropLast(1)
            result[result.lastIndex] = last.trimEnd() + "…"
            return result
        }
    }
}
