package com.pillcheck

import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.ExpectedDose
import com.pillcheck.domain.Medication
import com.pillcheck.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A course that has run out must stop being reminded about, and nothing else must.
 *
 * Both halves of that matter equally. A reminder that keeps firing for a medicine nobody has
 * any more is an alarm that cannot be cleared; a reminder that stops for one still being taken
 * is a missed dose. Which dates are allowed to end a course is therefore a tested rule rather
 * than a judgement made at the call site.
 */
class LapsedPrescriptionTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 20)

    private fun med(id: String, endsOn: LocalDate?) = Medication(
        id = id,
        name = "Med $id",
        strength = "10 mg",
        endsOn = endsOn,
    )

    @Test
    fun `a course is lapsed only after its end date`() {
        val ends = med("a", today)
        assertFalse(ends.lapsedOn(today.minusDays(1)))
        // The end date itself is still a day it is taken.
        assertFalse(ends.lapsedOn(today))
        assertTrue(ends.lapsedOn(today.plusDays(1)))
    }

    @Test
    fun `a medicine with no end date never lapses`() {
        val open = med("b", null)
        assertFalse(open.lapsedOn(today.plusYears(10)))
        assertTrue(open.activeOn(today.plusYears(10)))
    }

    @Test
    fun `being switched off still beats having no end date`() {
        val removed = med("c", null).copy(active = false)
        assertFalse(removed.activeOn(today))
    }

    @Test
    fun `a lapsed medicine leaves the dose it was part of`() {
        val live = med("live", null)
        val done = med("done", today.minusDays(1))
        val slot = DoseSlot(
            id = "morning",
            timeOfDay = LocalTime.of(9, 0),
            items = listOf(DoseItem("live", 1), DoseItem("done", 2)),
        )
        val at = today.atTime(9, 0).atZone(zone).toInstant()

        val expectation = ExpectedDose.compute(
            slot = slot,
            scheduledAt = at,
            medications = mapOf(live.id to live, done.id to done),
            previousEvent = null,
            zone = zone,
        )

        assertEquals(listOf("live"), expectation.lines.map { it.medId })
        assertEquals(1, expectation.totalCount)
    }

    @Test
    fun `the dose is dated by when it is due, not by today`() {
        val ending = med("ending", today)
        val slot = DoseSlot(
            id = "morning",
            timeOfDay = LocalTime.of(9, 0),
            items = listOf(DoseItem("ending", 1)),
        )

        // Due on the last valid day: still expected.
        val onTheDay: Instant = today.atTime(9, 0).atZone(zone).toInstant()
        assertEquals(
            1,
            ExpectedDose.compute(slot, onTheDay, mapOf(ending.id to ending), null, zone).totalCount,
        )

        // Due the day after: gone, whatever today happens to be when this runs.
        val dayAfter: Instant = today.plusDays(1).atTime(9, 0).atZone(zone).toInstant()
        assertEquals(
            0,
            ExpectedDose.compute(slot, dayAfter, mapOf(ending.id to ending), null, zone).totalCount,
        )
    }

    // ------------------------------------------------------------------ what the parser ends

    @Test
    fun `a stated expiry ends the course`() {
        val parsed = PrescriptionParser.parse(
            """
            amoxicillin 500 mg
            Take 1 capsule by mouth three times daily
            Prescribed November 1, 2026
            Day supply 10
            0 refills before December 1, 2026
            """.trimIndent(),
        )
        val medicine = parsed.medicines.single()
        assertEquals(LocalDate.of(2026, 12, 1), medicine.endsOn())
    }

    @Test
    fun `supply arithmetic alone never ends a course`() {
        // Thirty days, written two months ago, no refill line: a chronic medicine renewed
        // without the export saying so looks exactly like this. Ending it here would switch
        // off a live reminder, so nothing is ended.
        val parsed = PrescriptionParser.parse(
            """
            lamoTRIgine 100 mg
            Take 1 tablet by mouth twice daily
            Prescribed September 1, 2026
            Day supply 30
            """.trimIndent(),
        )
        val medicine = parsed.medicines.single()
        assertNull(medicine.endsOn())
    }

    @Test
    fun `the prescriber and the directions are kept`() {
        val parsed = PrescriptionParser.parse(
            """
            levETIRAcetam 1,000 mg
            Commonly known as: Keppra
            Take 1 tablet by mouth twice daily
            Quantity 60
            Approved by Dr. Jane Okafor, MD
            """.trimIndent(),
        )
        val medicine = parsed.medicines.single()
        assertEquals("1000 mg", medicine.strength)
        assertNotNull(medicine.prescriber)
        assertTrue(medicine.prescriber!!.startsWith("Dr. Jane Okafor"))
        assertEquals("Take 1 tablet by mouth twice daily", medicine.instructions)
    }
}
