package com.dosed

import com.dosed.domain.CourseFinished
import com.dosed.domain.Medicine
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * A course of a stated number of days, counted from the first dose actually taken.
 *
 * Two rules decide everything here, and they pull in opposite directions on purpose:
 *
 * Only the prescription may state a course. Most medicines do not end, and a day supply is how
 * much was dispensed rather than how long to take it for, so nothing is derived (user,
 * 2026-12-02).
 *
 * A course that is stated ends exactly once, at the last dose of its final day, and says so
 * there. Nothing is notified afterwards.
 */
class CourseTest {

    private val start = LocalDate.of(2026, 12, 2)

    private fun course(days: Int?, startedOn: LocalDate? = start) = Medicine(
        id = 1,
        name = "amoxicillin",
        strength = "500 mg",
        courseDays = days,
        courseStartedOn = startedOn,
    )

    @Test
    fun `day one is a day of the course`() {
        val ten = course(10)

        // Ten days from the 2nd ends on the 11th, not the 12th.
        assertEquals(LocalDate.of(2026, 12, 11), ten.courseEndsOn())
        assertEquals(1, ten.courseDayOn(start))
        assertEquals(10, ten.courseDayOn(LocalDate.of(2026, 12, 11)))
    }

    @Test
    fun `the final day is the last day it is taken`() {
        val ten = course(10)
        val last = LocalDate.of(2026, 12, 11)

        assertTrue(ten.isLastCourseDayOn(last))
        // Still taken on the final day, and gone the day after.
        assertTrue(ten.activeOn(last))
        assertFalse(ten.activeOn(last.plusDays(1)))
        assertTrue(ten.courseFinishedBy(last.plusDays(1)))
    }

    @Test
    fun `a one day course finishes on the dose that starts it`() {
        val single = course(1)

        assertTrue(single.isLastCourseDayOn(start))
        assertFalse(single.activeOn(start.plusDays(1)))
    }

    @Test
    fun `a course that has not been started has no end`() {
        // The prescription says ten days; none of them has happened yet. Counting from the
        // written date would finish a course that was never begun, and on a real export that
        // date can be a year old.
        val waiting = course(10, startedOn = null)

        assertNull(waiting.courseEndsOn())
        assertNull(waiting.courseDayOn(start))
        assertFalse(waiting.courseFinishedBy(start.plusYears(2)))
        assertTrue(waiting.activeOn(start.plusYears(2)))
    }

    @Test
    fun `a medicine with no course never ends`() {
        val keppra = Medicine(id = 2, name = "levETIRAcetam", strength = "1000 mg")

        assertNull(keppra.courseEndsOn())
        assertTrue(keppra.activeOn(start.plusYears(10)))
    }

    @Test
    fun `a stated expiry still ends a medicine that has no course`() {
        val expired = Medicine(
            id = 3,
            name = "levothyroxine",
            strength = "25 mcg",
            endsOn = LocalDate.of(2024, 5, 8),
        )

        assertFalse(expired.activeOn(start))
    }

    // ------------------------------------------------------------------ what the parser reads

    private fun parsed(text: String): PrescriptionParser.ParsedMedicine =
        PrescriptionParser.parse(text, start).medicines.single()

    @Test
    fun `the directions stating a course are read`() {
        assertEquals(10, parsed("amoxicillin 500 mg\nTake 1 capsule three times daily for 10 days").courseDays)
        assertEquals(
            7,
            parsed("prednisoLONE 5 mg\nTake 2 tablets by mouth daily for the next 7 days").courseDays,
        )
        assertEquals(5, parsed("cefUROXime 250 mg\nTake 1 tablet twice daily x 5 days").courseDays)
    }

    @Test
    fun `a day supply is not a course`() {
        // The whole of the rule. 90 tablets and three refills is how much was dispensed; it says
        // nothing about how long the medicine is taken for, and a medicine like this one does not
        // end at all.
        val keppra = parsed(
            """
            levETIRAcetam 1,000 mg tablet
            Take 2 tablets (2,000 mg) by mouth twice daily.
            3 refills before December 1, 2027
            Prescription Details
            Prescribed December 1, 2025
            Day supply 90
            """.trimIndent(),
        )

        assertNull(keppra.courseDays)
        assertEquals(90, keppra.daySupply)
    }

    @Test
    fun `a misread number of days is treated as no course at all`() {
        // Out of range reads as nothing stated, which is the answer that keeps reminding. A
        // wrongly read course would stop a medicine, which is the failure that matters.
        assertNull(parsed("colchicine 500 mcg\nTake 1 tablet daily for 900 days").courseDays)
    }

    @Test
    fun `the end of a course is said in the past tense, once`() {
        assertEquals(
            "amoxicillin: that was the last dose of the 10 day course.",
            CourseFinished("amoxicillin", 10).wording(),
        )
    }
}
