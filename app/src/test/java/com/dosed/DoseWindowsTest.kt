package com.dosed

import com.dosed.domain.DoseWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SPEC.md section 3's worked examples, as tests. The window arithmetic decides when a dose closes
 * as Missed, so it is the second most consequential piece of pure logic in the app.
 */
class DoseWindowsTest {

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun `nine and nine gives eight hours each`() {
        val windows = DoseWindows.windows(listOf(at(9), at(21)))

        assertEquals(2, windows.size)
        assertTrue(windows.all { it.liveMinutes == 8 * 60 })
        // The morning dose closes at 5 PM, the evening one at 5 AM.
        assertEquals(at(17), windows.first { it.minuteOfDay == at(9) }.closesAtMinuteOfDay)
        assertEquals(at(5), windows.first { it.minuteOfDay == at(21) }.closesAtMinuteOfDay)
    }

    @Test
    fun `once daily gets twenty hours, so a day out does not lose it`() {
        val windows = DoseWindows.windows(listOf(at(9)))

        assertEquals(20 * 60, windows.single().liveMinutes)
        assertEquals(at(5), windows.single().closesAtMinuteOfDay)
    }

    @Test
    fun `four a day six hours apart gets two hours each`() {
        val windows = DoseWindows.windows(listOf(at(6), at(12), at(18), at(0)))

        assertEquals(4, windows.size)
        assertTrue(windows.all { it.liveMinutes == 2 * 60 })
    }

    @Test
    fun `forty minutes apart gives thirty minutes, closing as the next one opens`() {
        val windows = DoseWindows.windows(listOf(at(9), at(9, 40)))
        val first = windows.first { it.minuteOfDay == at(9) }
        val second = windows.first { it.minuteOfDay == at(9, 40) }

        assertEquals(30, first.liveMinutes)
        // The same rule seen from both ends: the windows meet and never overlap, so one photo can
        // never clear two doses.
        assertEquals(10, second.earlyMinutes)
        assertEquals(second.opensAtMinuteOfDay, first.closesAtMinuteOfDay)
    }

    @Test
    fun `the early window is a quarter of the gap back, capped at an hour`() {
        val wide = DoseWindows.windows(listOf(at(9), at(21)))
        // A quarter of twelve hours is three, so the cap binds.
        assertTrue(wide.all { it.earlyMinutes == 60 })

        val narrow = DoseWindows.windows(listOf(at(9), at(11)))
        assertEquals(30, narrow.first { it.minuteOfDay == at(11) }.earlyMinutes)
    }

    @Test
    fun `no dose is ever live for less than the floor`() {
        // Ten minutes apart: three quarters of the gap would be seven and a half minutes, and a
        // dose nobody can clear in time is worse than two windows that touch.
        val windows = DoseWindows.windows(listOf(at(9), at(9, 10)))

        assertTrue(windows.all { it.liveMinutes >= 15 })
    }

    @Test
    fun `the windows never overlap when the floor is not binding`() {
        val times = listOf(at(8), at(12, 30), at(18), at(22, 15))
        val windows = DoseWindows.windows(times)

        for (window in windows) {
            val next = windows.firstOrNull { it.minuteOfDay > window.minuteOfDay } ?: continue
            assertTrue(
                "the ${window.minuteOfDay} window runs past the next dose's opening",
                window.minuteOfDay + window.liveMinutes <= next.minuteOfDay - next.earlyMinutes,
            )
        }
    }

    @Test
    fun `adding a dose time resizes its neighbour`() {
        val before = DoseWindows.windowFor(at(9), listOf(at(9), at(21)))
        val after = DoseWindows.windowFor(at(9), listOf(at(9), at(9, 40), at(21)))

        assertEquals(8 * 60, before.liveMinutes)
        assertEquals(30, after.liveMinutes)
    }

    @Test
    fun `the lead no longer binds below itself`() {
        // Three hours apart, under the four hour lead, so three quarters of the gap is used.
        val windows = DoseWindows.windows(listOf(at(9), at(12)))

        assertEquals(135, windows.first { it.minuteOfDay == at(9) }.liveMinutes)
    }
}
