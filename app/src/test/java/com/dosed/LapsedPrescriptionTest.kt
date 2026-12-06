package com.dosed

import com.dosed.domain.DoseContent
import com.dosed.domain.DoseTime
import com.dosed.domain.ExpectedDose
import com.dosed.domain.Medicine
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * A course that has run out must stop being reminded about, and nothing else must.
 *
 * Both halves of that matter equally. A reminder that keeps firing for a medicine nobody has any
 * more is an alarm that cannot be cleared; a reminder that stops for one still being taken is a
 * missed dose. Which dates are allowed to end a course is therefore a tested rule rather than a
 * judgement made at the call site.
 *
 * Ported from the previous build's suite onto the new domain types.
 */
class LapsedPrescriptionTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 20)

    private fun med(id: Long, endsOn: LocalDate?) = Medicine(
        id = id,
        name = "Med $id",
        strength = "10 mg",
        endsOn = endsOn,
    )

    private fun morning(vararg contents: DoseContent) =
        DoseTime(id = 1, minuteOfDay = 9 * 60, contents = contents.toList())

    @Test
    fun `a course is lapsed only after its end date`() {
        val ends = med(1, today)

        assertFalse(ends.lapsedOn(today.minusDays(1)))
        // The end date itself is still a day it is taken.
        assertFalse(ends.lapsedOn(today))
        assertTrue(ends.lapsedOn(today.plusDays(1)))
    }

    @Test
    fun `a medicine with no end date never lapses`() {
        val open = med(2, null)

        assertFalse(open.lapsedOn(today.plusYears(10)))
        assertTrue(open.activeOn(today.plusYears(10)))
    }

    @Test
    fun `being switched off still beats having no end date`() {
        val removed = med(3, null).copy(active = false)

        assertFalse(removed.activeOn(today))
    }

    @Test
    fun `a lapsed medicine leaves the dose it was part of`() {
        val live = med(10, null)
        val done = med(11, today.minusDays(1))
        val dose = morning(DoseContent(live.id, 1), DoseContent(done.id, 2))

        val expectation = ExpectedDose.compute(
            doseTime = dose,
            dueOn = today,
            medicines = mapOf(live.id to live, done.id to done),
        )

        // Dropped from the expectation entirely: an expectation holding a medicine nobody has any
        // more is a check that can never pass.
        assertEquals(listOf(live.id), expectation.lines.map { it.medicineId })
        assertEquals(1, expectation.totalCount)
    }

    @Test
    fun `the dose is dated by when it is due, not by today`() {
        val ending = med(12, today)
        val dose = morning(DoseContent(ending.id, 1))
        val medicines = mapOf(ending.id to ending)

        // Due on the last valid day: still expected.
        val onTheDay = today.atTime(9, 0).atZone(zone).toInstant()
        assertEquals(1, ExpectedDose.compute(dose, onTheDay, zone, medicines).totalCount)

        // Due the day after: gone, whatever today happens to be when this runs.
        val dayAfter = today.plusDays(1).atTime(9, 0).atZone(zone).toInstant()
        assertEquals(0, ExpectedDose.compute(dose, dayAfter, zone, medicines).totalCount)
    }

    @Test
    fun `the two contents groups are what the check does and does not expect`() {
        val pill = med(20, null)
        val inhaler = med(21, null).copy(requiresImage = false)
        val dose = morning(DoseContent(pill.id, 2), DoseContent(inhaler.id, 1))

        val expectation = ExpectedDose.compute(
            doseTime = dose,
            dueOn = today,
            medicines = mapOf(pill.id to pill, inhaler.id to inhaler),
        )

        // Only the first group forms the expectation the check runs against.
        assertEquals(listOf(pill.id), expectation.checked.map { it.medicineId })
        assertEquals(listOf(inhaler.id), expectation.listed.map { it.medicineId })
        assertEquals(2, expectation.checkedCount)
        assertEquals(3, expectation.totalCount)
        assertFalse(expectation.nothingToPhotograph)
    }

    @Test
    fun `a dose with everything in the no-image group has nothing to photograph`() {
        val inhaler = med(22, null).copy(requiresImage = false)
        val dose = morning(DoseContent(inhaler.id, 1))

        val expectation = ExpectedDose.compute(dose, today, mapOf(inhaler.id to inhaler))

        assertTrue(expectation.nothingToPhotograph)
        assertFalse(expectation.isEmpty)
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
            Prescription expired on December 1, 2026.
            """.trimIndent(),
            today,
        )

        assertEquals(LocalDate.of(2026, 12, 1), parsed.medicines.single().endsOn())
    }

    @Test
    fun `a refill-by date never ends a course`() {
        // The same course, dated the way an export actually dates it. "0 refills before" is the
        // last day the pharmacy will fill it without a new authorisation, and reading it as the
        // last day the medicine is taken ends every medicine printed under that line at once.
        // Only a stated expiry ends anything (user, 2026-12-02).
        val parsed = PrescriptionParser.parse(
            """
            amoxicillin 500 mg
            Take 1 capsule by mouth three times daily
            Prescribed November 1, 2026
            Day supply 10
            0 refills before December 1, 2026
            """.trimIndent(),
            today,
        )
        val medicine = parsed.medicines.single()

        assertNull(medicine.endsOn())
        // Still read, and still worth showing: it is when the repeat has to be collected.
        assertEquals(LocalDate.of(2026, 12, 1), medicine.refillsUntil)
    }

    @Test
    fun `supply arithmetic alone never ends a course`() {
        // Thirty days, written two months ago, no refill line: a chronic medicine renewed without
        // the export saying so looks exactly like this. Ending it here would switch off a live
        // reminder, so nothing is ended. SPEC.md section 8.
        val parsed = PrescriptionParser.parse(
            """
            lamoTRIgine 100 mg
            Take 1 tablet by mouth twice daily
            Prescribed September 1, 2026
            Day supply 30
            """.trimIndent(),
            today,
        )

        assertNull(parsed.medicines.single().endsOn())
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
            today,
        )
        val medicine = parsed.medicines.single()

        // A thousand milligrams is a dosing fact, not a thousands separator to be dropped.
        assertEquals("1000 mg", medicine.strength)
        assertNotNull(medicine.prescriber)
        assertTrue(medicine.prescriber!!.startsWith("Dr. Jane Okafor"))
        assertEquals("Take 1 tablet by mouth twice daily", medicine.instructions)
    }
}
