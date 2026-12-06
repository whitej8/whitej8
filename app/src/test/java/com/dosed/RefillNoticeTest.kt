package com.dosed

import com.dosed.domain.RefillNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * The refill-by date is said ahead of time and never after.
 *
 * It ends nothing: the medicine goes on being taken and goes on being reminded about. What it
 * affects is the pharmacy, so the useful moment is before it passes, while there is still time to
 * get the repeat written. Afterwards there is nothing to say, and a notice about a date two months
 * gone is noise on a screen whose job is the next dose (user, 2026-12-02).
 */
class RefillNoticeTest {

    private val today = LocalDate.of(2026, 12, 2)

    @Test
    fun `a date already past says nothing at all`() {
        // The export the app was tested against says "3 refills before December 1, 2026", read on
        // the 2nd. Yesterday is not news.
        assertNull(RefillNotice.daysLeft(LocalDate.of(2026, 12, 1), today))
        assertNull(RefillNotice.daysLeft(LocalDate.of(2026, 10, 1), today))
    }

    @Test
    fun `today is the last day`() {
        assertEquals(0, RefillNotice.daysLeft(today, today))
        assertEquals(
            "folic acid: today is the last day to collect a refill.",
            RefillNotice.wording("folic acid", today, 0),
        )
    }

    @Test
    fun `inside the lead time it says how long is left`() {
        val inAWeek = today.plusDays(7)

        assertEquals(7, RefillNotice.daysLeft(inAWeek, today))
        assertEquals(
            "folic acid: refills last until 9 December, 7 days away.",
            RefillNotice.wording("folic acid", inAWeek, 7),
        )
    }

    @Test
    fun `the edge of the lead time is inside it`() {
        assertEquals(14, RefillNotice.daysLeft(today.plusDays(14), today))
        assertNull(RefillNotice.daysLeft(today.plusDays(15), today))
    }

    @Test
    fun `tomorrow is said in words rather than as one day`() {
        assertEquals(
            "folic acid: tomorrow is the last day to collect a refill.",
            RefillNotice.wording("folic acid", today.plusDays(1), 1),
        )
    }

    @Test
    fun `no date means nothing to say`() {
        assertNull(RefillNotice.daysLeft(null, today))
    }
}
