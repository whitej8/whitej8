package com.pillcheck.export

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.pillcheck.data.repo.DoseLogRepository
import com.pillcheck.domain.DoseEvent
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Export from History: a date range, then CSV for spreadsheets or a black-and-white PDF for
 * printing or a doctor visit.
 *
 * Files are written to the app's cache and handed out through the share sheet, so nothing is
 * left sitting in shared storage.
 */
class LogExporter(private val context: Context) {

    private val dir: File get() = File(context.cacheDir, "exports").apply { mkdirs() }

    fun exportCsv(
        events: List<DoseEvent>,
        namesById: Map<String, String>,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): File {
        val file = File(dir, "pill-check-$from-to-$to.csv")
        file.writeText(LogCsv.render(events, namesById, zone))
        return file
    }

    fun exportPdf(
        events: List<DoseEvent>,
        namesById: Map<String, String>,
        summaries: Map<String, DoseLogRepository.Summary>,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): File {
        val document = PdfDocument()
        val text = Paint().apply { color = BLACK; textSize = 9f; isAntiAlias = true }
        val bold = Paint().apply {
            color = BLACK
            textSize = 10f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val title = Paint().apply {
            color = BLACK
            textSize = 15f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val rule = Paint().apply { color = BLACK; strokeWidth = 0.5f }

        val rows = LogCsv.rows(events, namesById, zone)
        var pageNumber = 1
        var page = startPage(document, pageNumber)
        var canvas = page.canvas
        var y = MARGIN + 24f

        canvas.drawText("Pill Check — medication log", MARGIN, y, title)
        y += 16f
        canvas.drawText(
            "${DATE.format(from)} to ${DATE.format(to)}",
            MARGIN,
            y,
            text,
        )
        y += 22f

        // Header row.
        drawRow(canvas, LogCsv.HEADER, y, bold)
        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rule)
        y += 12f

        for (row in rows) {
            if (y > PAGE_HEIGHT - MARGIN - 40f) {
                document.finishPage(page)
                pageNumber++
                page = startPage(document, pageNumber)
                canvas = page.canvas
                y = MARGIN + 20f
                drawRow(canvas, LogCsv.HEADER, y, bold)
                y += 6f
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rule)
                y += 12f
            }
            drawRow(canvas, row, y, text)
            y += 13f
        }

        // Per-medicine summary, which is what a doctor usually reads first.
        if (summaries.isNotEmpty()) {
            if (y > PAGE_HEIGHT - MARGIN - 120f) {
                document.finishPage(page)
                pageNumber++
                page = startPage(document, pageNumber)
                canvas = page.canvas
                y = MARGIN + 20f
            }
            y += 16f
            canvas.drawText("Summary", MARGIN, y, bold)
            y += 14f
            drawRow(
                canvas,
                listOf("Medicine", "Doses", "In full", "Partial", "Missed", "Median late"),
                y,
                bold,
                SUMMARY_COLUMNS,
            )
            y += 6f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rule)
            y += 12f
            summaries.forEach { (medId, summary) ->
                drawRow(
                    canvas,
                    listOf(
                        namesById[medId] ?: medId,
                        summary.prescribedDoses.toString(),
                        summary.takenInFull.toString(),
                        summary.partial.toString(),
                        summary.missed.toString(),
                        summary.medianMinutesLate?.let { "$it min" } ?: "—",
                    ),
                    y,
                    text,
                    SUMMARY_COLUMNS,
                )
                y += 13f
            }
        }

        document.finishPage(page)
        val file = File(dir, "pill-check-$from-to-$to.pdf")
        file.outputStream().use(document::writeTo)
        document.close()
        return file
    }

    private fun startPage(document: PdfDocument, number: Int): PdfDocument.Page =
        document.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), number).create(),
        )

    private fun drawRow(
        canvas: android.graphics.Canvas,
        cells: List<String>,
        y: Float,
        paint: Paint,
        columns: FloatArray = LOG_COLUMNS,
    ) {
        cells.forEachIndexed { index, cell ->
            val x = MARGIN + (columns.getOrNull(index) ?: 0f)
            canvas.drawText(cell, x, y, paint)
        }
    }

    private companion object {
        /** A4 at 72 dpi. */
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
        const val MARGIN = 36f
        const val BLACK = 0xFF000000.toInt()

        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

        /** Column offsets, in points from the left margin. */
        val LOG_COLUMNS = floatArrayOf(0f, 70f, 130f, 300f, 350f, 400f, 470f)
        val SUMMARY_COLUMNS = floatArrayOf(0f, 180f, 240f, 300f, 360f, 420f)
    }
}
