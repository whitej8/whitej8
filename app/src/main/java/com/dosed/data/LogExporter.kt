package com.dosed.data

import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.dosed.DosedApp
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.LogCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The log, out of the app and into something a doctor can read.
 *
 * A first class feature rather than a hidden one, reachable from History and from Settings. What
 * it carries is decided in `LogCsv`, where a test holds it to the columns it promised.
 */
class LogExporter(private val app: DosedApp) {

    private val folder: File
        get() = File(app.filesDir, "exports").apply { mkdirs() }

    /** Where the files are, said plainly on the settings screen. */
    val folderLabel: String get() = "Dosed, internal storage, exports"

    suspend fun rows(zone: ZoneId = ZoneId.systemDefault()): List<LogCsv.Row> =
        withContext(Dispatchers.IO) {
            val log = app.database.doseLog()
            val slots = app.database.schedule().slotList().associateBy { it.id }
            log.allClosed().map { event ->
                LogCsv.Row(
                    doseTime = slots[event.slotId]
                        ?.let { DoseTimeFormat.label(it.minuteOfDay) }
                        ?: "",
                    scheduledAt = Instant.ofEpochMilli(event.scheduledUtcMillis),
                    closedAt = event.closedUtcMillis?.let(Instant::ofEpochMilli),
                    status = event.status,
                    medicines = log.lines(event.id).map { "${it.medicationName} x${it.expectedCount}" },
                    checkVerdict = event.checkVerdict,
                )
            }
        }

    suspend fun writeCsv(): File = withContext(Dispatchers.IO) {
        val file = File(folder, "dosed-log-${stamp()}.csv")
        file.writeText(LogCsv.write(rows()))
        file
    }

    /** Black and white, because it is a log to read rather than a thing to look at. */
    suspend fun writePdf(): File = withContext(Dispatchers.IO) {
        val rows = rows()
        val document = PdfDocument()
        val text = Paint().apply { textSize = 10f; isAntiAlias = true }
        val heading = Paint().apply { textSize = 14f; isFakeBoldText = true; isAntiAlias = true }

        var page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        var y = 56f
        var pageNumber = 1
        page.canvas.drawText("Dosed, dose log", 40f, y, heading)
        y += 24f

        for (row in rows) {
            if (y > 800f) {
                document.finishPage(page)
                pageNumber++
                page = document.startPage(
                    PdfDocument.PageInfo.Builder(595, 842, pageNumber).create(),
                )
                y = 56f
            }
            val date = DateTimeFormatter.ofPattern("yyyy-MM-dd")
                .format(row.scheduledAt.atZone(ZoneId.systemDefault()))
            page.canvas.drawText(
                "$date   ${row.doseTime}   ${LogCsv.label(row.status)}",
                40f,
                y,
                text,
            )
            y += 14f
            page.canvas.drawText("    ${row.medicines.joinToString("; ")}", 40f, y, text)
            y += 14f
            row.checkVerdict?.let {
                page.canvas.drawText("    $it", 40f, y, text)
                y += 14f
            }
            y += 6f
        }
        document.finishPage(page)

        val file = File(folder, "dosed-log-${stamp()}.pdf")
        file.outputStream().use { document.writeTo(it) }
        document.close()
        file
    }

    fun shareIntent(file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        return Intent(Intent.ACTION_SEND)
            .setType(if (file.extension == "pdf") "application/pdf" else "text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /**
     * Override photos are kept for their retention and then deleted. The row keeps what the
     * check said, so the log stays complete after the picture has gone (SPEC.md section 12).
     */
    suspend fun deleteOldOverridePhotos(now: Long = System.currentTimeMillis()) {
        val days = app.settings.current().photoRetentionDays
        val before = now - days * 86_400_000L
        for (event in app.database.doseLog().photosOlderThan(before)) {
            app.photos.deleteOverridePhoto(event.id)
            app.database.doseLog().clearPhotoPath(event.id)
        }
    }

    private fun stamp(): String = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
        .format(Instant.now().atZone(ZoneId.systemDefault()))

    companion object {
        fun isOverride(status: DoseStatus): Boolean = status == DoseStatus.CLEARED_BY_HAND
    }
}
