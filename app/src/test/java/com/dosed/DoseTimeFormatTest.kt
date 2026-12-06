package com.dosed

import com.dosed.domain.DoseTimeFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * One way of writing a dose time, and one way of writing a length of time, so that the two can
 * never be mistaken for each other on the same card (SPEC.md section 3).
 */
class DoseTimeFormatTest {

    @Test
    fun `a dose time is written as a clock time`() {
        assertEquals("9:00 AM", DoseTimeFormat.label(9 * 60))
        assertEquals("9:40 PM", DoseTimeFormat.label(21 * 60 + 40))
        assertEquals("12:00 AM", DoseTimeFormat.label(0))
    }

    @Test
    fun `a heading says dose, so the figure beside it cannot be read as one`() {
        assertEquals("9:00 PM Dose", DoseTimeFormat.heading(21 * 60))
    }

    @Test
    fun `a countdown is hours and minutes`() {
        assertEquals("3:42", DoseTimeFormat.countdown(3 * 3_600_000L + 42 * 60_000L))
        assertEquals("0:07", DoseTimeFormat.countdown(7 * 60_000L))
        assertEquals("12:00", DoseTimeFormat.countdown(12 * 3_600_000L))
    }

    @Test
    fun `a countdown rounds up, so it never says nothing is left while there is`() {
        // One second left is still a minute to take the dose in, not zero.
        assertEquals("0:01", DoseTimeFormat.countdown(1_000L))
        assertEquals("0:00", DoseTimeFormat.countdown(0L))
        assertEquals("0:00", DoseTimeFormat.countdown(-5_000L))
    }

    @Test
    fun `a length in words reads as a length`() {
        assertEquals("40 minutes", DoseTimeFormat.spellDuration(40))
        assertEquals("1 minute", DoseTimeFormat.spellDuration(1))
        assertEquals("1 hour", DoseTimeFormat.spellDuration(60))
        assertEquals("8 hours", DoseTimeFormat.spellDuration(480))
        assertEquals("2 h 30 min", DoseTimeFormat.spellDuration(150))
    }
}
