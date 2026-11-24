package com.dosed

import com.dosed.domain.ImportPlan
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "1 then 2" has to survive the trip from the directions to the schedule. SPEC.md section 8.
 */
class ImportPlanTest {

    private fun plan(text: String): ImportPlan.PlannedMedicine =
        ImportPlan.from(PrescriptionParser.parse(text).medicines).single()

    @Test
    fun `twice daily becomes two doses of the same count`() {
        val planned = plan("METFORMIN HCL ER 500 MG TABS\nTake 1 tablet by mouth twice daily")

        assertEquals(2, planned.doses.size)
        assertTrue(planned.doses.all { it.count == 1 })
        assertEquals(planned.doses.map { it.minuteOfDay }.sorted(), planned.doses.map { it.minuteOfDay })
    }

    @Test
    fun `two tablets at one time stays two`() {
        val planned = plan("ATORVASTATIN CALCIUM 20 MG TABS\nTake 2 tablets by mouth at bedtime")

        assertEquals(1, planned.doses.size)
        assertEquals(2, planned.doses.single().count)
        assertEquals(21 * 60, planned.doses.single().minuteOfDay)
    }

    @Test
    fun `a split dose keeps both counts, and both doses`() {
        val planned = plan(
            "PREDNISONE 5 MG TABS\n" +
                "Take 1 tablet by mouth in the morning and 2 tablets at bedtime",
        )

        // The second time is implied rather than stated, so the plan proposes it twelve hours
        // from the one that was stated, and the amounts stay in the order the directions read.
        // Dropping the amount would drop a dose.
        assertEquals(listOf(1, 2), planned.doses.map { it.count })
        assertEquals(listOf(9 * 60, 21 * 60), planned.doses.map { it.minuteOfDay })
        assertEquals(PrescriptionParser.Confidence.LOW, planned.parsed.confidence)
    }

    @Test
    fun `spreading the day anchors on the time that was stated`() {
        assertEquals(listOf(9 * 60), ImportPlan.spread(1, 9 * 60))
        assertEquals(listOf(9 * 60, 21 * 60), ImportPlan.spread(2, 9 * 60))
        assertEquals(listOf(8 * 60, 16 * 60, 0), ImportPlan.spread(3, 8 * 60))
        assertEquals(listOf(21 * 60, 9 * 60), ImportPlan.spread(2, 21 * 60))
    }

    @Test
    fun `as needed is not scheduled`() {
        val planned = plan("VENTOLIN HFA 90 MCG/ACT INHA\n2 puffs every 6 hours as needed")

        assertTrue(planned.doses.isEmpty())
    }

    @Test
    fun `dose times are collected once each, in the order the day runs`() {
        val medicines = PrescriptionParser.parse(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily
            ATORVASTATIN CALCIUM 20 MG TABS
            Take 2 tablets by mouth at bedtime
            LISINOPRIL 10 MG TABS
            Take 1 tablet by mouth every morning
            """.trimIndent(),
        ).medicines

        val times = ImportPlan.doseTimes(ImportPlan.from(medicines))

        assertEquals(times.sorted(), times)
        assertEquals(times.distinct(), times)
        assertTrue("no morning dose was proposed", times.any { it in (6 * 60)..(11 * 60) })
    }
}
