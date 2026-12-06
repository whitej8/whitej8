package com.dosed.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The log as a doctor would read it.
 *
 * **It carries no images, no delay counts, no retake counts and no location.** That is not an
 * oversight to be filled in later: a column that quietly appears in something a doctor sees is
 * the failure this guards against, which is why the absent columns are asserted by a test
 * (SPEC.md section 12).
 */
object LogCsv {

    /** One closed dose. Everything the export is allowed to know about it. */
    data class Row(
        val doseTime: String,
        val scheduledAt: Instant,
        val closedAt: Instant?,
        val status: DoseStatus,
        val medicines: List<String>,
        /** What the check said, and only on an override. */
        val checkVerdict: String?,
    )

    val COLUMNS = listOf("Date", "Dose time", "Medicines", "Status", "Closed", "What the check said")

    /** Columns that must never appear here. The test holds this list to its word. */
    val FORBIDDEN = listOf("photo", "image", "location", "latitude", "longitude", "retake", "delay")

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun write(rows: List<Row>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        appendLine(COLUMNS.joinToString(",") { escape(it) })
        for (row in rows) {
            val scheduled = row.scheduledAt.atZone(zone)
            appendLine(
                listOf(
                    DATE.format(scheduled),
                    row.doseTime,
                    row.medicines.joinToString("; "),
                    label(row.status),
                    row.closedAt?.atZone(zone)?.let(TIME::format) ?: "",
                    row.checkVerdict.orEmpty(),
                ).joinToString(",") { escape(it) },
            )
        }
    }

    /** Recorded late is its own word: it is a log correction, not a dose taken on time. */
    fun label(status: DoseStatus): String = when (status) {
        DoseStatus.OPEN -> "Open"
        DoseStatus.TAKEN -> "Taken"
        // Not "cleared by hand", which sounds like a failure got waved through. The person
        // looked at the pills and said they were right, which is a review (user, 2026-12-02).
        DoseStatus.CLEARED_BY_HAND -> "Taken, manual review"
        DoseStatus.MISSED -> "Missed"
        DoseStatus.RECORDED_LATE -> "Recorded late"
    }

    private fun escape(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}
