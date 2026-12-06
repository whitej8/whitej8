package com.dosed

import com.dosed.domain.ScheduleWarning
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The warning names the risk, not the arithmetic, and then allows the time. SPEC.md section 8.
 */
class ScheduleWarningTest {

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun `two doses close enough to be open at once are warned about`() {
        val warning = ScheduleWarning.crowding(at(9, 40), listOf(at(9), at(21)))

        assertNotNull(warning)
        assertTrue(warning!!, warning.startsWith("Both doses would be open at the same time."))
        assertTrue(warning, warning.contains("40 minutes apart"))
        assertTrue(warning, warning.contains("one handful could clear either"))
    }

    @Test
    fun `the headline says how close they are`() {
        assertEquals("40 minutes apart", ScheduleWarning.headline(at(9, 40), listOf(at(9))))
    }

    @Test
    fun `twice daily is not warned about`() {
        assertNull(ScheduleWarning.crowding(at(21), listOf(at(9))))
        assertNull(ScheduleWarning.headline(at(21), listOf(at(9))))
    }

    @Test
    fun `the first dose time of all has nothing to overlap`() {
        assertNull(ScheduleWarning.crowding(at(9), emptyList()))
    }

    @Test
    fun `eight hours apart is exactly far enough`() {
        // Two four hour windows meet and do not overlap.
        assertNull(ScheduleWarning.crowding(at(17), listOf(at(9))))
        assertNotNull(ScheduleWarning.crowding(at(16, 30), listOf(at(9))))
    }

    @Test
    fun `the ring wraps, so a late time can crowd an early one`() {
        val warning = ScheduleWarning.crowding(at(23, 30), listOf(at(2)))

        assertNotNull(warning)
        assertTrue(warning!!, warning.contains("2:30 hours apart") || warning.contains("2 h 30 min apart"))
    }

    private fun assertEquals(expected: String, actual: String?) =
        org.junit.Assert.assertEquals(expected, actual)
}
