package com.dosed

import com.dosed.domain.DoseSchedule
import com.dosed.domain.DoseSchedule.SlotSpec
import com.dosed.domain.ScheduleWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Turning the ring of dose times into actual moments: when a dose opens, when it is due, and when
 * it closes as Missed. SPEC.md section 3.
 */
class DoseScheduleTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")
    private val day: LocalDate = LocalDate.of(2026, 11, 24)

    private fun at(hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant()

    private val morning = SlotSpec(id = 1, minuteOfDay = 9 * 60)
    private val evening = SlotSpec(id = 2, minuteOfDay = 21 * 60)

    @Test
    fun `a dose opens four hours early and closes four hours late`() {
        val occurrence = DoseSchedule.occurrences(listOf(morning, evening), at(12), zone)
            .first { it.slotId == 1L && it.dueAt == at(9) }

        assertEquals(at(5), occurrence.opensAt)
        assertEquals(at(13), occurrence.closesAt)
    }

    @Test
    fun `what is live is what can be cleared now`() {
        val slots = listOf(morning, evening)

        assertTrue(DoseSchedule.live(slots, at(4, 30), zone).isEmpty())
        assertEquals(listOf(1L), DoseSchedule.live(slots, at(5, 1), zone).map { it.slotId })
        assertEquals(listOf(1L), DoseSchedule.live(slots, at(12, 59), zone).map { it.slotId })
        assertTrue(DoseSchedule.live(slots, at(13, 1), zone).none { it.slotId == 1L })
    }

    @Test
    fun `a sane day never has two doses open at once`() {
        val slots = listOf(morning, evening)

        for (minute in 0 until 1440) {
            val live = DoseSchedule.live(slots, day.atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant(), zone)
            assertTrue("two doses were live at minute $minute", live.size <= 1)
        }
    }

    @Test
    fun `dose times closer than two windows are open together, which is the warned about case`() {
        // Forty minutes apart with a four hour window either side: both are open for most of the day.
        val slots = listOf(SlotSpec(1, 9 * 60), SlotSpec(2, 9 * 60 + 40))

        assertEquals(2, DoseSchedule.live(slots, at(9, 20), zone).size)
        assertNotNull(ScheduleWarning.crowding(9 * 60 + 40, listOf(9 * 60)))
    }

    @Test
    fun `the repeat is anchored to the dose time, not to now`() {
        val occurrence = DoseSchedule.occurrences(listOf(morning, evening), at(9), zone)
            .first { it.dueAt == at(9) }

        // Asleep until 10:50 with a 9:00 dose and a ten minute repeat fires at 11:00, not 11:20.
        assertEquals(at(11), DoseSchedule.nextRepeat(occurrence, at(10, 50), 10))
        assertEquals(at(9, 10), DoseSchedule.nextRepeat(occurrence, at(9, 5), 10))
    }

    @Test
    fun `the repeat stops at the cutoff rather than sounding all night`() {
        val occurrence = DoseSchedule.occurrences(listOf(morning, evening), at(9), zone)
            .first { it.dueAt == at(9) }

        assertNull(DoseSchedule.nextRepeat(occurrence, at(12, 55), 10))
    }

    @Test
    fun `a repeat shorter than Doze allows is raised to the floor`() {
        val occurrence = DoseSchedule.occurrences(listOf(morning, evening), at(9), zone)
            .first { it.dueAt == at(9) }

        assertEquals(at(9, 10), DoseSchedule.nextRepeat(occurrence, at(9, 1), 1))
    }

    @Test
    fun `a dose time that does not fall today is not scheduled today`() {
        // 24 Nov 2026 is a Tuesday; this one is Mondays only.
        val mondays = SlotSpec(id = 3, minuteOfDay = 9 * 60, daysOfWeek = 0b0000001)

        val today = DoseSchedule.occurrences(listOf(mondays), at(12), zone)
            .map { it.dueAt.atZone(zone).toLocalDate() }

        assertTrue(today.none { it == day })
        assertTrue("the Monday before should still be in range", today.any { it == day.minusDays(1) })
    }

    @Test
    fun `the next wake is the soonest thing that has to happen`() {
        val slots = listOf(morning, evening)

        // At 04:00 the next thing is the morning dose opening at 05:00.
        assertEquals(at(5), DoseSchedule.nextWake(slots, at(4), zone))
        // At 08:30 it is the dose itself.
        assertEquals(at(9), DoseSchedule.nextWake(slots, at(8, 30), zone))
        // At 10:00 it is that dose closing at 13:00, before the evening one opens at 17:00.
        assertEquals(at(13), DoseSchedule.nextWake(slots, at(10), zone))
    }

    @Test
    fun `with no dose times there is nothing to wake for`() {
        assertNull(DoseSchedule.nextWake(emptyList(), at(9), zone))
        assertTrue(DoseSchedule.live(emptyList(), at(9), zone).isEmpty())
    }
}
