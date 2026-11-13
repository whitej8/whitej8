package com.pillcheck.export

import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The doctor log as CSV: one row per medicine per dose, exactly the seven columns the spec
 * lists. No images, delays or locations, because none of those are in the log to begin with.
 *
 * Pure string building, so the export format is unit-testable.
 */
object LogCsv {

    val HEADER = listOf("Date", "Scheduled", "Medicine", "Prescribed", "Taken", "Taken at", "Status")

    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

    /** A row's own status: the dose may be partial while one of its medicines was fully taken. */
    fun statusOf(line: DoseLine): DoseStatus = when {
        line.taken <= 0 -> DoseStatus.MISSED
        line.complete -> DoseStatus.TAKEN
        else -> DoseStatus.PARTIAL
    }

    fun rows(
        events: List<DoseEvent>,
        namesById: Map<String, String>,
        zone: ZoneId,
    ): List<List<String>> = events
        .sortedBy { it.scheduledAt }
        .flatMap { event ->
            val scheduled = event.scheduledAt.atZone(zone)
            event.lines.map { line ->
                listOf(
                    DATE.format(scheduled),
                    TIME.format(scheduled),
                    namesById[line.medId] ?: line.medId,
                    line.prescribed.toString(),
                    line.taken.toString(),
                    line.takenAt?.let { TIME.format(it.atZone(zone)) }.orEmpty(),
                    statusOf(line).label,
                )
            }
        }

    fun render(
        events: List<DoseEvent>,
        namesById: Map<String, String>,
        zone: ZoneId,
    ): String = buildString {
        appendLine(HEADER.joinToString(",") { escape(it) })
        rows(events, namesById, zone).forEach { row ->
            appendLine(row.joinToString(",") { escape(it) })
        }
    }

    /** RFC 4180: quote anything with a comma, a quote or a newline; double the quotes. */
    fun escape(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}
