package com.dosed

import com.dosed.domain.EvenSplit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An evenly split day, offered after a dose time is moved by hand.
 *
 * The gap between doses is what keeps each dose window clear of its neighbours, so an even day is
 * the one that works. It is still only ever a proposal: moving one time is deliberate, and the
 * other times belong to the person too (user, 2026-12-02).
 */
class EvenSplitTest {

    private fun at(hour: Int) = hour * 60

    @Test
    fun `twelve hours apart is even, eleven is not`() {
        assertTrue(EvenSplit.isEven(listOf(at(9), at(21))))
        assertFalse(EvenSplit.isEven(listOf(at(9), at(20))))
    }

    @Test
    fun `evenness is measured round the clock`() {
        // 22:00 and 10:00 are twelve hours apart in both directions; the day does not stop at
        // midnight.
        assertTrue(EvenSplit.isEven(listOf(at(22), at(10))))
        assertTrue(EvenSplit.isEven(listOf(at(8), at(16), at(0))))
    }

    @Test
    fun `an even day is offered nothing`() {
        assertNull(EvenSplit.offerFor(listOf(at(9), at(21))))
        // One time cannot be unevenly spaced, and nor can none.
        assertNull(EvenSplit.offerFor(listOf(at(9))))
        assertNull(EvenSplit.offerFor(emptyList()))
    }

    @Test
    fun `the earliest time stays and the rest of the day moves to meet it`() {
        // Three doses crowded into the morning: eight hours apart from the first of them.
        assertEquals(
            listOf(at(8), at(16), at(0)),
            EvenSplit.offerFor(listOf(at(8), at(10), at(13))),
        )
    }

    @Test
    fun `two uneven times become twelve hours apart`() {
        assertEquals(listOf(at(7), at(19)), EvenSplit.offerFor(listOf(at(7), at(13))))
    }

    @Test
    fun `four doses are six hours apart`() {
        assertEquals(
            listOf(at(6), at(12), at(18), at(0)),
            EvenSplit.evenlyFrom(at(6), 4),
        )
    }

    @Test
    fun `two times at the same minute are one time, so there is nothing to offer`() {
        assertNull(EvenSplit.offerFor(listOf(at(9), at(9))))
    }
}
