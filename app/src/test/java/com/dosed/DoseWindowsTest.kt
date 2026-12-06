package com.dosed

import com.dosed.domain.DoseWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One window, the same either side of every dose time. SPEC.md section 3, as it now stands.
 */
class DoseWindowsTest {

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun `a dose can be taken four hours either side of its time`() {
        val window = DoseWindows.windowFor(at(21))

        assertEquals(4 * 60, window.earlyMinutes)
        assertEquals(4 * 60, window.liveMinutes)
        assertEquals(at(17), window.opensAtMinuteOfDay)
        assertEquals(at(1), window.closesAtMinuteOfDay)
    }

    @Test
    fun `every dose gets the same window, whatever its neighbours do`() {
        val sparse = DoseWindows.windows(listOf(at(9)))
        val crowded = DoseWindows.windows(listOf(at(9), at(9, 40), at(21)))

        assertTrue(sparse.all { it.liveMinutes == 4 * 60 })
        assertTrue(crowded.all { it.liveMinutes == 4 * 60 })
    }

    @Test
    fun `the window is one setting and the whole day follows it`() {
        val short = DoseWindows.Settings(windowMinutes = 30)
        val window = DoseWindows.windowFor(at(9), short)

        assertEquals(at(8, 30), window.opensAtMinuteOfDay)
        assertEquals(at(9, 30), window.closesAtMinuteOfDay)
    }

    @Test
    fun `twice daily leaves a gap with nothing open in it`() {
        val windows = DoseWindows.windows(listOf(at(9), at(21)))

        // 9 AM closes at 1 PM and 9 PM opens at 5 PM: four hours where Today counts down.
        assertEquals(at(13), windows.first { it.minuteOfDay == at(9) }.closesAtMinuteOfDay)
        assertEquals(at(17), windows.first { it.minuteOfDay == at(21) }.opensAtMinuteOfDay)
        assertTrue(DoseWindows.overlapping(listOf(at(9), at(21))).isEmpty())
    }

    @Test
    fun `dose times closer than two windows overlap, and are reported`() {
        val overlapping = DoseWindows.overlapping(listOf(at(9), at(9, 40), at(21)))

        assertEquals(listOf(at(9) to at(9, 40)), overlapping)
    }

    @Test
    fun `the gap is measured the short way round the clock`() {
        assertEquals(60, DoseWindows.gapBetween(at(23, 30), at(0, 30)))
        assertEquals(40, DoseWindows.gapBetween(at(9), at(9, 40)))
        assertEquals(12 * 60, DoseWindows.gapBetween(at(9), at(21)))
    }

    @Test
    fun `a late dose and an early one can overlap across midnight`() {
        assertEquals(
            listOf(at(1) to at(23)),
            DoseWindows.overlapping(listOf(at(23), at(1))),
        )
    }
}
