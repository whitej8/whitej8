package com.pillcheck

import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.HouseholdSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    private val settings = HouseholdSettings()

    private fun slot(
        time: LocalTime = LocalTime.of(9, 0),
        days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
        delayOverride: Int? = null,
        id: String = "slot-morning",
    ) = DoseSlot(id = id, label = "Morning", timeOfDay = time, daysOfWeek = days, alertDelayOverrideMinutes = delayOverride)

    private fun at(date: String, time: String): Instant =
        LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    @Test
    fun `occurrence resolves on a scheduled day`() {
        val monday = LocalDate.parse("2026-11-16")
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        val result = DoseTimeline.occurrenceOn(slot(days = setOf(DayOfWeek.MONDAY)), monday, zone)
        assertEquals(at("2026-11-16", "09:00"), result)
    }

    @Test
    fun `occurrence is null on an unscheduled day`() {
        val tuesday = LocalDate.parse("2026-11-17")
        assertNull(DoseTimeline.occurrenceOn(slot(days = setOf(DayOfWeek.MONDAY)), tuesday, zone))
    }

    @Test
    fun `next occurrence skips to the next scheduled weekday`() {
        val fromTuesday = at("2026-11-17", "10:00")
        val next = DoseTimeline.nextOccurrence(slot(days = setOf(DayOfWeek.FRIDAY)), fromTuesday, zone)
        assertEquals(at("2026-11-20", "09:00"), next)
    }

    @Test
    fun `next occurrence today when the time has not passed`() {
        val next = DoseTimeline.nextOccurrence(slot(), at("2026-11-16", "08:00"), zone)
        assertEquals(at("2026-11-16", "09:00"), next)
    }

    @Test
    fun `next occurrence rolls to tomorrow once the time has passed`() {
        val next = DoseTimeline.nextOccurrence(slot(), at("2026-11-16", "09:01"), zone)
        assertEquals(at("2026-11-17", "09:00"), next)
    }

    @Test
    fun `next occurrence is null when no days are selected`() {
        assertNull(DoseTimeline.nextOccurrence(slot(days = emptySet()), at("2026-11-16", "08:00"), zone))
    }

    @Test
    fun `previous occurrence finds the dose that is still open`() {
        val previous = DoseTimeline.previousOccurrence(slot(), at("2026-11-16", "09:40"), zone)
        assertEquals(at("2026-11-16", "09:00"), previous)
    }

    @Test
    fun `schedule follows local wall clock across a DST change`() {
        // US DST ends 2026-11-01. A 9am dose stays 9am local on both sides of it.
        val before = DoseTimeline.occurrenceOn(slot(), LocalDate.parse("2026-10-31"), zone)!!
        val after = DoseTimeline.occurrenceOn(slot(), LocalDate.parse("2026-11-02"), zone)!!
        assertEquals(9, before.atZone(zone).hour)
        assertEquals(9, after.atZone(zone).hour)
    }

    @Test
    fun `early window opens 60 minutes before by default`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(at("2026-11-16", "08:00"), DoseTimeline.earlyWindowOpensAt(slot(), scheduled))
        assertTrue(DoseTimeline.canClearEarly(slot(), scheduled, at("2026-11-16", "08:05")))
        assertFalse(DoseTimeline.canClearEarly(slot(), scheduled, at("2026-11-16", "07:55")))
    }

    @Test
    fun `watcher alert lands exactly one delay after T`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(
            at("2026-11-16", "09:30"),
            DoseTimeline.watcherAlertAt(scheduled, Duration.ofMinutes(30)),
        )
    }

    @Test
    fun `escalation lands two delays after T`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(
            at("2026-11-16", "10:00"),
            DoseTimeline.watcherEscalationAt(scheduled, Duration.ofMinutes(30)),
        )
    }

    @Test
    fun `per-slot override beats the household alert delay`() {
        assertEquals(Duration.ofMinutes(30), DoseTimeline.alertDelay(slot(), settings))
        assertEquals(
            Duration.ofMinutes(15),
            DoseTimeline.alertDelay(slot(delayOverride = 15), settings),
        )
    }

    @Test
    fun `per-slot override is clamped to the 5 minute grid`() {
        assertEquals(
            Duration.ofMinutes(240),
            DoseTimeline.alertDelay(slot(delayOverride = 9999), settings),
        )
        assertEquals(
            Duration.ofMinutes(5),
            DoseTimeline.alertDelay(slot(delayOverride = 1), settings),
        )
    }

    @Test
    fun `repeat grid stays anchored to T so a sleeping phone catches up`() {
        val scheduled = at("2026-11-16", "09:00")
        val delay = Duration.ofMinutes(30)
        // Phone asleep until 10:50; the next firing is 11:00, not 11:20.
        assertEquals(
            at("2026-11-16", "11:00"),
            DoseTimeline.nextRepeatAfter(scheduled, delay, at("2026-11-16", "10:50")),
        )
        assertEquals(
            at("2026-11-16", "09:30"),
            DoseTimeline.nextRepeatAfter(scheduled, delay, scheduled),
        )
        assertEquals(
            scheduled,
            DoseTimeline.nextRepeatAfter(scheduled, delay, at("2026-11-16", "08:00")),
        )
    }

    @Test
    fun `hard deadline defaults to T plus four hours`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(at("2026-11-16", "13:00"), DoseTimeline.hardDeadlineAt(slot(), scheduled))
    }

    @Test
    fun `lateness never goes negative`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(
            Duration.ZERO,
            DoseTimeline.lateness(scheduled, at("2026-11-16", "08:30")),
        )
        assertEquals(
            Duration.ofMinutes(47),
            DoseTimeline.lateness(scheduled, at("2026-11-16", "09:47")),
        )
    }

    // ---- one photo cannot satisfy two slots -------------------------------------------------

    private val morning = slot(time = LocalTime.of(9, 0), id = "morning")
    private val evening = slot(time = LocalTime.of(21, 0), id = "evening")

    @Test
    fun `photo goes to the nearest open slot`() {
        val chosen = DoseTimeline.slotForPhoto(
            slots = listOf(morning, evening),
            now = at("2026-11-16", "09:05"),
            zone = zone,
            settings = settings,
            clearedIds = emptySet(),
        )
        assertEquals("morning", chosen?.first?.id)
    }

    @Test
    fun `a cleared slot is skipped so the next photo lands on the other one`() {
        val morningAt = at("2026-11-16", "09:00")
        val chosen = DoseTimeline.slotForPhoto(
            slots = listOf(morning, evening),
            now = at("2026-11-16", "20:40"),
            zone = zone,
            settings = settings,
            clearedIds = setOf(DoseEvent.idFor("morning", morningAt)),
        )
        assertEquals("evening", chosen?.first?.id)
        assertEquals(at("2026-11-16", "21:00"), chosen?.second)
    }

    @Test
    fun `two slots close together each keep their own timeline`() {
        val first = slot(time = LocalTime.of(9, 0), id = "a")
        val second = slot(time = LocalTime.of(9, 30), id = "b")
        val firstAt = at("2026-11-16", "09:00")

        val one = DoseTimeline.slotForPhoto(
            slots = listOf(first, second),
            now = at("2026-11-16", "09:02"),
            zone = zone,
            settings = settings,
            clearedIds = emptySet(),
        )
        assertEquals("a", one?.first?.id)

        // After the 9:00 dose is cleared, a second photo at 9:32 must go to the 9:30 slot and
        // must not re-clear the first one.
        val two = DoseTimeline.slotForPhoto(
            slots = listOf(first, second),
            now = at("2026-11-16", "09:32"),
            zone = zone,
            settings = settings,
            clearedIds = setOf(DoseEvent.idFor("a", firstAt)),
        )
        assertEquals("b", two?.first?.id)
    }

    @Test
    fun `no candidate when nothing is open and nothing is near`() {
        val onlyMonday = slot(days = setOf(DayOfWeek.MONDAY), id = "mon")
        val chosen = DoseTimeline.slotForPhoto(
            slots = listOf(onlyMonday),
            now = at("2026-11-18", "15:00"),
            zone = zone,
            settings = settings,
            clearedIds = emptySet(),
        )
        assertNull(chosen)
    }

    @Test
    fun `event ids are stable and slot-scoped`() {
        val scheduled = at("2026-11-16", "09:00")
        assertEquals(
            DoseEvent.idFor("morning", scheduled),
            DoseEvent.idFor("morning", scheduled),
        )
        assertNotNull(DoseEvent.idFor("morning", scheduled))
        assertTrue(DoseEvent.idFor("morning", scheduled) != DoseEvent.idFor("evening", scheduled))
    }
}
