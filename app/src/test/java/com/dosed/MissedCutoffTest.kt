package com.dosed

import com.dosed.domain.DoseSchedule
import com.dosed.domain.DoseWindows
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A dose always closes at its cutoff, and the cutoff does not depend on a row that can go
 * missing.
 *
 * The live state of a dose in flight is deleted when the dose closes and was written separately
 * from the event itself. An open dose whose row had gone used to be skipped by the sweep and
 * stayed open for ever: Today kept offering a dose from days ago, and the caregiver was never
 * told it had been missed (audit, 2026-11-30).
 */
class MissedCutoffTest {

    private val nineAm = 1_764_000_000_000L
    private val fourHours = 4 * 60 * 60_000L

    @Test
    fun `the cutoff written when the dose opened is the one that counts`() {
        val stored = nineAm + fourHours

        assertEquals(stored, DoseSchedule.missedCutoff(nineAm, stored))
    }

    @Test
    fun `a window changed mid-dose does not move a cutoff already running`() {
        val stored = nineAm + fourHours
        val wider = DoseWindows.Settings(windowMinutes = 12 * 60)

        assertEquals(stored, DoseSchedule.missedCutoff(nineAm, stored, wider))
    }

    @Test
    fun `with no stored cutoff the dose still has one`() {
        assertEquals(nineAm + fourHours, DoseSchedule.missedCutoff(nineAm, null))
    }

    @Test
    fun `the computed cutoff follows the window setting`() {
        val short = DoseWindows.Settings(windowMinutes = 30)

        assertEquals(nineAm + 30 * 60_000L, DoseSchedule.missedCutoff(nineAm, null, short))
    }
}
