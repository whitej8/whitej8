package com.dosed

import com.dosed.domain.DoseStatus
import com.dosed.domain.LogCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * **Keep this test and extend it; never delete it to make room.** It is what stops a future
 * column quietly adding a location or a retake count to something a doctor sees (SPEC.md
 * section 12).
 */
class LogCsvTest {

    private val zone: ZoneId = ZoneId.of("UTC")

    private fun row(
        status: DoseStatus = DoseStatus.TAKEN,
        verdict: String? = null,
    ) = LogCsv.Row(
        doseTime = "9:00 AM",
        scheduledAt = Instant.parse("2026-11-24T14:00:00Z"),
        closedAt = Instant.parse("2026-11-24T14:04:00Z"),
        status = status,
        medicines = listOf("Metformin 500 mg", "Lisinopril 10 mg"),
        checkVerdict = verdict,
    )

    @Test
    fun `the export carries no images, no location, no retakes and no delays`() {
        val csv = LogCsv.write(listOf(row(), row(DoseStatus.MISSED)), zone).lowercase()

        for (forbidden in LogCsv.FORBIDDEN) {
            assertTrue("the export mentions '$forbidden'", !csv.contains(forbidden))
        }
    }

    @Test
    fun `the columns are the ones a doctor was promised`() {
        val header = LogCsv.write(emptyList(), zone).lineSequence().first()

        assertEquals("Date,Dose time,Medicines,Status,Closed,What the check said", header)
    }

    @Test
    fun `an override carries what the check said at the time`() {
        val csv = LogCsv.write(
            listOf(row(DoseStatus.CLEARED_BY_HAND, "2 Metformin matched, 1 expected.")),
            zone,
        )

        assertTrue(csv, csv.contains("Taken, manual review"))
        assertTrue(csv, csv.contains("2 Metformin matched, 1 expected."))
    }

    @Test
    fun `a dose recorded late is not a dose taken on time`() {
        val csv = LogCsv.write(listOf(row(DoseStatus.RECORDED_LATE)), zone)

        assertTrue(csv, csv.contains("Recorded late"))
        assertTrue(csv, !csv.contains(",Taken,"))
    }

    @Test
    fun `a medicine list with a comma in it does not break the columns`() {
        val csv = LogCsv.write(
            listOf(row().copy(medicines = listOf("Metformin 500 mg", "Vitamin D, 1000 iu"))),
            zone,
        )
        val line = csv.lineSequence().drop(1).first()

        // Quoted, so the row still has exactly six columns.
        assertTrue(line, line.contains("\"Metformin 500 mg; Vitamin D, 1000 iu\""))
    }
}
