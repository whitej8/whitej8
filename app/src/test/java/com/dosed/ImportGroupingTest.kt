package com.dosed

import com.dosed.domain.ImportPlan
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an import puts where.
 *
 * Medicines arrive in groups, one per dose time; a once-a-day medicine with nothing said about
 * when goes in the morning; and a medicine with no dose time of its own goes into **no group at
 * all** and is in no dose until it is dragged into one (user, 2026-11-29).
 */
class ImportGroupingTest {

    private fun plan(text: String): List<ImportPlan.PlannedMedicine> =
        ImportPlan.from(PrescriptionParser.parse(text).medicines)

    private val morning = 9 * 60
    private val evening = 21 * 60

    @Test
    fun `once a day with nothing said about when goes in the morning`() {
        val planned = plan(
            """
            LISINOPRIL 10 MG TABS
            Take 1 tablet by mouth daily
            """.trimIndent(),
        )

        assertEquals(1, planned.size)
        assertEquals(listOf(morning), planned.single().doses.map { it.minuteOfDay })
    }

    @Test
    fun `twice a day is two groups, morning and evening`() {
        val planned = plan(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
            """.trimIndent(),
        )

        assertEquals(listOf(morning, evening), planned.single().doses.map { it.minuteOfDay })
    }

    @Test
    fun `a medicine with no dose time is in no group at all`() {
        val planned = plan(
            """
            VENTOLIN HFA 90 MCG/ACT INHA
            2 puffs every 6 hours as needed
            """.trimIndent(),
        )

        assertEquals(1, planned.size)
        assertTrue(planned.single().doses.isEmpty())
        assertTrue(ImportPlan.doseTimes(planned).isEmpty())
    }

    @Test
    fun `the groups are the distinct dose times, in the order the day runs`() {
        val planned = plan(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
            LISINOPRIL 10 MG TABS
            Take 1 tablet by mouth daily
            VENTOLIN HFA 90 MCG/ACT INHA
            2 puffs every 6 hours as needed
            """.trimIndent(),
        )

        // Two groups for three medicines, and the as-needed one is in neither.
        assertEquals(listOf(morning, evening), ImportPlan.doseTimes(planned))
        val unscheduled = planned.filter { it.doses.isEmpty() }.map { it.parsed.name }
        assertEquals(1, unscheduled.size)
        assertTrue(unscheduled.single(), unscheduled.single().contains("VENTOLIN", true))
    }

    @Test
    fun `an amount stated for a time is kept exactly, never averaged`() {
        val planned = plan(
            """
            ATORVASTATIN CALCIUM 20 MG TABS
            Take 2 tablets by mouth at bedtime
            """.trimIndent(),
        )

        assertEquals(listOf(2), planned.single().doses.map { it.count })
    }
}
