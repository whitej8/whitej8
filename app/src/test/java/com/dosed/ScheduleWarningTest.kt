package com.dosed

import com.dosed.domain.ScheduleWarning
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The warning states the consequence and then allows the time anyway. SPEC.md section 8.
 */
class ScheduleWarningTest {

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun `nine forty beside nine is warned about, with the window worked out`() {
        val warning = ScheduleWarning.crowding(at(9, 40), listOf(at(9), at(21)))

        assertNotNull(warning)
        assertTrue(warning!!, warning.contains("40 minutes after the 9:00 AM dose"))
        assertTrue(warning, warning.contains("30 minute window"))
        assertTrue(warning, warning.contains("close exactly as 9:40 AM opens"))
    }

    @Test
    fun `a time with room around it says nothing`() {
        assertNull(ScheduleWarning.crowding(at(14), listOf(at(9), at(21))))
    }

    @Test
    fun `the first dose time of all has nothing to crowd`() {
        assertNull(ScheduleWarning.crowding(at(9), emptyList()))
    }

    @Test
    fun `a time that crowds the one after it names that one`() {
        val warning = ScheduleWarning.crowding(at(20, 30), listOf(at(9), at(21)))

        assertNotNull(warning)
        assertTrue(warning!!, warning.contains("30 minutes before the 9:00 PM dose"))
    }

    @Test
    fun `the ring wraps, so a late time can crowd an early one`() {
        val warning = ScheduleWarning.crowding(at(23, 30), listOf(at(0), at(12)))

        assertNotNull(warning)
        assertTrue(warning!!, warning.contains("12:00 AM"))
    }
}
