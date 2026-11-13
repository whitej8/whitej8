package com.pillcheck

import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class DoseTimelineTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")
    private val settings = AppSettings()

    private fun slot(
        hour: Int,
        minute: Int = 0,
        id: String = "slot-$hour-$minute",
        days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    ) = DoseSlot(id = id, timeOfDay = LocalTime.of(hour, minute), daysOfWeek = days)

    private fun at(date: String, time: String): Instant =
        LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private val morning = slot(9, id = "morning")
    private val evening = slot(21, id = "evening")
    private val twice = listOf(morning, evening)

    // ---- occurrences ------------------------------------------------------------------------

    @Test
    fun `occurrence resolves on a scheduled day and not otherwise`() {
        val monday = LocalDate.parse("2026-11-16")
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        val mondayOnly = slot(9, days = setOf(DayOfWeek.MONDAY))
        assertEquals(at("2026-11-16", "09:00"), DoseTimeline.occurrenceOn(mondayOnly, monday, zone))
        assertNull(DoseTimeline.occurrenceOn(mondayOnly, monday.plusDays(1), zone))
    }

    @Test
    fun `next occurrence rolls forward and skips to the next scheduled weekday`() {
        assertEquals(
            at("2026-11-16", "09:00"),
            DoseTimeline.nextOccurrence(morning, at("2026-11-16", "08:00"), zone),
        )
        assertEquals(
            at("2026-11-17", "09:00"),
            DoseTimeline.nextOccurrence(morning, at("2026-11-16", "09:01"), zone),
        )
        val fridayOnly = slot(9, days = setOf(DayOfWeek.FRIDAY))
        assertEquals(
            at("2026-11-20", "09:00"),
            DoseTimeline.nextOccurrence(fridayOnly, at("2026-11-17", "10:00"), zone),
        )
    }

    @Test
    fun `schedule follows local wall clock across a DST change`() {
        val before = DoseTimeline.occurrenceOn(morning, LocalDate.parse("2026-10-31"), zone)!!
        val after = DoseTimeline.occurrenceOn(morning, LocalDate.parse("2026-11-02"), zone)!!
        assertEquals(9, before.atZone(zone).hour)
        assertEquals(9, after.atZone(zone).hour)
    }

    // ---- windows scale to the gap -----------------------------------------------------------

    @Test
    fun `early window is capped at 60 minutes for widely spaced doses`() {
        // 12 hour gap, a quarter of it is 3 hours, so the 60 minute cap wins.
        val window = DoseTimeline.earlyWindow(twice, at("2026-11-16", "21:00"), zone, settings)
        assertEquals(Duration.ofMinutes(60), window)
        assertEquals(
            at("2026-11-16", "20:00"),
            DoseTimeline.earlyWindowOpensAt(twice, at("2026-11-16", "21:00"), zone, settings),
        )
    }

    @Test
    fun `early window shrinks to a quarter of the gap for doses close together`() {
        // 9:00 and 9:40: a 40 minute gap, so the window is 10 minutes, not 60.
        val close = listOf(slot(9, id = "a"), slot(9, 40, id = "b"))
        val window = DoseTimeline.earlyWindow(close, at("2026-11-16", "09:40"), zone, settings)
        assertEquals(Duration.ofMinutes(10), window)
    }

    @Test
    fun `early window never reaches back into the previous dose`() {
        val close = listOf(slot(9, id = "a"), slot(9, 40, id = "b"))
        val secondAt = at("2026-11-16", "09:40")
        val opensAt = DoseTimeline.earlyWindowOpensAt(close, secondAt, zone, settings)
        assertTrue(opensAt.isAfter(at("2026-11-16", "09:00")))
    }

    @Test
    fun `can clear early only once the window has opened`() {
        val scheduled = at("2026-11-16", "21:00")
        assertFalse(
            DoseTimeline.canClearEarly(twice, scheduled, zone, settings, at("2026-11-16", "19:59")),
        )
        assertTrue(
            DoseTimeline.canClearEarly(twice, scheduled, zone, settings, at("2026-11-16", "20:01")),
        )
    }

    @Test
    fun `missed cutoff matches the spec's worked example`() {
        // 9 AM and 9 PM doses: the morning dose is Missed at 6 PM.
        assertEquals(
            at("2026-11-16", "18:00"),
            DoseTimeline.missedCutoffAt(twice, at("2026-11-16", "09:00"), zone, settings),
        )
    }

    @Test
    fun `missed cutoff scales down for doses close together`() {
        val close = listOf(slot(9, id = "a"), slot(9, 40, id = "b"))
        // 40 minute gap, a quarter is 10 minutes, so the first dose is Missed at 9:30.
        assertEquals(
            at("2026-11-16", "09:30"),
            DoseTimeline.missedCutoffAt(close, at("2026-11-16", "09:00"), zone, settings),
        )
    }

    @Test
    fun `a single daily dose falls back to a 24 hour gap`() {
        val once = listOf(morning)
        assertEquals(
            Duration.ofMinutes(60),
            DoseTimeline.earlyWindow(once, at("2026-11-16", "09:00"), zone, settings),
        )
        // 24 hour gap, a quarter is 6 hours, so cutoff is 6 hours before the next 9 AM.
        assertEquals(
            at("2026-11-17", "03:00"),
            DoseTimeline.missedCutoffAt(once, at("2026-11-16", "09:00"), zone, settings),
        )
    }

    @Test
    fun `windows and cutoff cannot overlap for any gap`() {
        val close = listOf(slot(9, id = "a"), slot(9, 20, id = "b"))
        val firstAt = at("2026-11-16", "09:00")
        val secondAt = at("2026-11-16", "09:20")
        val firstCutoff = DoseTimeline.missedCutoffAt(close, firstAt, zone, settings)
        val secondOpens = DoseTimeline.earlyWindowOpensAt(close, secondAt, zone, settings)
        // The first dose closes before the second one opens, so one photo can only clear one.
        assertTrue(!firstCutoff.isAfter(secondOpens))
    }

    // ---- the repeat -------------------------------------------------------------------------

    @Test
    fun `repeat grid stays anchored to T so a sleeping phone catches up`() {
        val scheduled = at("2026-11-16", "09:00")
        val cutoff = at("2026-11-16", "18:00")
        assertEquals(
            at("2026-11-16", "11:00"),
            DoseTimeline.nextRepeatAfter(scheduled, Duration.ofMinutes(30), at("2026-11-16", "10:50"), cutoff),
        )
        assertEquals(
            at("2026-11-16", "09:30"),
            DoseTimeline.nextRepeatAfter(scheduled, Duration.ofMinutes(30), scheduled, cutoff),
        )
    }

    @Test
    fun `the alarm stops at the missed cutoff instead of sounding all night`() {
        val scheduled = at("2026-11-16", "09:00")
        val cutoff = at("2026-11-16", "18:00")
        assertNull(
            DoseTimeline.nextRepeatAfter(
                scheduled,
                Duration.ofMinutes(30),
                at("2026-11-16", "17:45"),
                cutoff,
            ),
        )
    }

    @Test
    fun `late text lands one delay after T`() {
        assertEquals(
            at("2026-11-16", "09:30"),
            DoseTimeline.lateAt(at("2026-11-16", "09:00"), Duration.ofMinutes(30)),
        )
    }

    @Test
    fun `lateness never goes negative`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(Duration.ZERO, DoseTimeline.lateness(scheduled, at("2026-11-16", "08:30")))
        assertEquals(
            Duration.ofMinutes(47),
            DoseTimeline.lateness(scheduled, at("2026-11-16", "09:47")),
        )
    }

    // ---- one photo, one dose ----------------------------------------------------------------

    @Test
    fun `photo goes to the dose that is currently open`() {
        val chosen = DoseTimeline.doseForPhoto(
            slots = twice,
            now = at("2026-11-16", "09:05"),
            zone = zone,
            settings = settings,
            closedIds = emptySet(),
        )
        assertEquals("morning", chosen?.first?.id)
    }

    @Test
    fun `a closed dose is skipped so the next photo lands on the other one`() {
        val morningAt = at("2026-11-16", "09:00")
        val chosen = DoseTimeline.doseForPhoto(
            slots = twice,
            now = at("2026-11-16", "20:30"),
            zone = zone,
            settings = settings,
            closedIds = setOf(DoseEvent.idFor("morning", morningAt)),
        )
        assertEquals("evening", chosen?.first?.id)
        assertEquals(at("2026-11-16", "21:00"), chosen?.second)
    }

    @Test
    fun `nothing is open past the cutoff and before the next window`() {
        val chosen = DoseTimeline.doseForPhoto(
            slots = twice,
            now = at("2026-11-16", "19:00"),
            zone = zone,
            settings = settings,
            closedIds = emptySet(),
        )
        assertNull(chosen)
    }

    @Test
    fun `first dose of a day is found for the refill pop-up timing`() {
        assertEquals(
            at("2026-11-16", "09:00"),
            DoseTimeline.firstDoseOf(twice, LocalDate.parse("2026-11-16"), zone),
        )
    }

    @Test
    fun `event ids are stable and dose-scoped`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(DoseEvent.idFor("morning", scheduled), DoseEvent.idFor("morning", scheduled))
        assertTrue(DoseEvent.idFor("morning", scheduled) != DoseEvent.idFor("evening", scheduled))
    }
}
