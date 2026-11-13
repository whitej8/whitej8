package com.pillcheck

import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseStatus
import com.pillcheck.export.LogCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The export is what a doctor reads, so its shape is tested: the seven columns from the spec,
 * and nothing else.
 */
class LogCsvTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")

    private fun at(date: String, time: String): Instant =
        LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private val names = mapOf("a" to "Med A 10 mg", "b" to "Med B, 5 mg")

    private val partial = DoseEvent(
        id = "morning@1",
        slotId = "morning",
        scheduledAt = at("2026-11-13", "09:00"),
        lines = listOf(
            DoseLine("a", prescribed = 2, taken = 1, takenAt = at("2026-11-13", "09:42")),
            DoseLine("b", prescribed = 1, taken = 0),
        ),
        closedAt = at("2026-11-13", "09:42"),
    )

    @Test
    fun `header is exactly the spec's columns`() {
        assertEquals(
            listOf("Date", "Scheduled", "Medicine", "Prescribed", "Taken", "Taken at", "Status"),
            LogCsv.HEADER,
        )
    }

    @Test
    fun `one row per medicine per dose`() {
        val rows = LogCsv.rows(listOf(partial), names, zone)
        assertEquals(2, rows.size)
        assertEquals(
            listOf("2026-11-13", "9:00 AM", "Med A 10 mg", "2", "1", "9:42 AM", "Partial"),
            rows.first(),
        )
    }

    @Test
    fun `a row's status is its own, not the whole dose's`() {
        val mixed = partial.copy(
            lines = listOf(
                DoseLine("a", prescribed = 2, taken = 2, takenAt = at("2026-11-13", "09:10")),
                DoseLine("b", prescribed = 1, taken = 0),
            ),
        )
        assertEquals(DoseStatus.PARTIAL, mixed.status)
        val rows = LogCsv.rows(listOf(mixed), names, zone)
        assertEquals("Taken", rows[0].last())
        assertEquals("Missed", rows[1].last())
    }

    @Test
    fun `a missed row has no time taken`() {
        val rows = LogCsv.rows(listOf(partial), names, zone)
        assertEquals("", rows[1][5])
        assertEquals("Missed", rows[1][6])
    }

    @Test
    fun `a carried-over medicine keeps the time it was actually taken`() {
        val carried = partial.copy(
            lines = listOf(
                DoseLine("a", prescribed = 2, taken = 2, takenAt = at("2026-11-13", "21:05")),
            ),
        )
        val rows = LogCsv.rows(listOf(carried), names, zone)
        // Scheduled in the morning, taken with the evening dose, on the morning dose's row.
        assertEquals("9:00 AM", rows.single()[1])
        assertEquals("9:05 PM", rows.single()[5])
    }

    @Test
    fun `fields with commas are quoted`() {
        assertEquals("plain", LogCsv.escape("plain"))
        assertEquals("\"Med B, 5 mg\"", LogCsv.escape("Med B, 5 mg"))
        assertEquals("\"say \"\"hi\"\"\"", LogCsv.escape("say \"hi\""))
        assertTrue(LogCsv.render(listOf(partial), names, zone).contains("\"Med B, 5 mg\""))
    }

    @Test
    fun `rows come out in dose order`() {
        val evening = partial.copy(
            id = "evening@1",
            slotId = "evening",
            scheduledAt = at("2026-11-13", "21:00"),
            lines = listOf(DoseLine("a", 1, 1, at("2026-11-13", "21:02"))),
        )
        val rows = LogCsv.rows(listOf(evening, partial), names, zone)
        assertEquals("9:00 AM", rows.first()[1])
        assertEquals("9:00 PM", rows.last()[1])
    }

    @Test
    fun `the export carries no image, delay or location column`() {
        val text = LogCsv.render(listOf(partial), names, zone).lowercase()
        listOf("photo", "image", "delay", "retake", "lat", "lon", "wifi").forEach { word ->
            assertFalse("export leaked $word", text.contains(word))
        }
    }
}
