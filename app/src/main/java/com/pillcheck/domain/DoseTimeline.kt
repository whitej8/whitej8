package com.pillcheck.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Every dose time (T) runs the same timeline:
 *
 * ```
 * T - early window   dose can be cleared early from here
 * T                  alarm: Take now / Delay / Take at home
 * T + delay          alarm sounds again   AND   "not taken, 30 min late" goes to the SMS list
 * every delay after  alarm sounds again
 * missed cutoff      alarm stops, dose logged Missed, "dose missed" goes to the SMS list
 * ```
 *
 * Both windows scale to the gap between doses rather than being fixed, so two dose times close
 * together cannot overlap and one photo can only ever clear one dose:
 *
 *  - **early window** = min(60 min cap, gap to the previous dose x 1/4)
 *  - **missed cutoff** = the next dose time minus (gap to it x 1/4)
 *
 * With 9:00 AM and 9:00 PM doses the gap is 12 h, so the morning dose opens at 8:00 AM (capped)
 * and is missed at 6:00 PM.
 *
 * Pure functions, no Android types: this is the part that has to be right.
 */
object DoseTimeline {

    /** A day with no other dose on either side still needs a finite gap. */
    private val FALLBACK_GAP: Duration = Duration.ofHours(24)

    fun occurrenceOn(slot: DoseSlot, date: LocalDate, zone: ZoneId): Instant? {
        if (!slot.active) return null
        if (date.dayOfWeek !in slot.daysOfWeek) return null
        return date.atTime(slot.timeOfDay).atZone(zone).toInstant()
    }

    /** First firing at or after [from]. Searches eight days, so a single weekday resolves. */
    fun nextOccurrence(slot: DoseSlot, from: Instant, zone: ZoneId): Instant? {
        if (!slot.active || slot.daysOfWeek.isEmpty()) return null
        var date = from.atZone(zone).toLocalDate()
        repeat(8) {
            val at = occurrenceOn(slot, date, zone)
            if (at != null && !at.isBefore(from)) return at
            date = date.plusDays(1)
        }
        return null
    }

    fun previousOccurrence(slot: DoseSlot, at: Instant, zone: ZoneId): Instant? {
        if (!slot.active || slot.daysOfWeek.isEmpty()) return null
        var date = at.atZone(zone).toLocalDate()
        repeat(8) {
            val t = occurrenceOn(slot, date, zone)
            if (t != null && !t.isAfter(at)) return t
            date = date.minusDays(1)
        }
        return null
    }

    /** Every dose on the calendar between two instants, across all dose times. */
    fun occurrencesBetween(
        slots: List<DoseSlot>,
        from: Instant,
        to: Instant,
        zone: ZoneId,
    ): List<Pair<DoseSlot, Instant>> {
        val out = mutableListOf<Pair<DoseSlot, Instant>>()
        for (slot in slots.filter { it.active }) {
            var cursor = from
            while (true) {
                val next = nextOccurrence(slot, cursor, zone) ?: break
                if (next.isAfter(to)) break
                out += slot to next
                cursor = next.plusMillis(1)
            }
        }
        return out.sortedBy { it.second }
    }

    /**
     * The dose before [scheduledAt], across every dose time. Used for the gap, so a 9 AM and a
     * 9:30 AM dose get windows that cannot touch.
     */
    fun previousDose(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
    ): Pair<DoseSlot, Instant>? = slots.filter { it.active }
        .mapNotNull { slot ->
            previousOccurrence(slot, scheduledAt.minusMillis(1), zone)?.let { slot to it }
        }
        .maxByOrNull { it.second }

    fun nextDose(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
    ): Pair<DoseSlot, Instant>? = slots.filter { it.active }
        .mapNotNull { slot -> nextOccurrence(slot, scheduledAt.plusMillis(1), zone)?.let { slot to it } }
        .minByOrNull { it.second }

    fun gapBefore(slots: List<DoseSlot>, scheduledAt: Instant, zone: ZoneId): Duration =
        previousDose(slots, scheduledAt, zone)
            ?.let { Duration.between(it.second, scheduledAt) }
            ?.takeIf { !it.isZero && !it.isNegative }
            ?: FALLBACK_GAP

    fun gapAfter(slots: List<DoseSlot>, scheduledAt: Instant, zone: ZoneId): Duration =
        nextDose(slots, scheduledAt, zone)
            ?.let { Duration.between(scheduledAt, it.second) }
            ?.takeIf { !it.isZero && !it.isNegative }
            ?: FALLBACK_GAP

    /** min(cap, gap to the previous dose x fraction). Never overlaps the previous dose. */
    fun earlyWindow(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
        settings: AppSettings,
    ): Duration {
        val scaled = gapBefore(slots, scheduledAt, zone)
            .multipliedBy((settings.missedCutoffFraction * 1000).toLong())
            .dividedBy(1000)
        val cap = Duration.ofMinutes(settings.earlyWindowCapMinutes.toLong())
        return if (scaled < cap) scaled else cap
    }

    fun earlyWindowOpensAt(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
        settings: AppSettings,
    ): Instant = scheduledAt.minus(earlyWindow(slots, scheduledAt, zone, settings))

    fun canClearEarly(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
        settings: AppSettings,
        now: Instant,
    ): Boolean = !now.isBefore(earlyWindowOpensAt(slots, scheduledAt, zone, settings))

    /**
     * The dose is Missed once the next dose time is closer than (gap x fraction). The alarm
     * stops there -- a dose that can never be cleared must not keep sounding all night.
     */
    fun missedCutoffAt(
        slots: List<DoseSlot>,
        scheduledAt: Instant,
        zone: ZoneId,
        settings: AppSettings,
    ): Instant {
        val gap = gapAfter(slots, scheduledAt, zone)
        val margin = gap.multipliedBy((settings.missedCutoffFraction * 1000).toLong()).dividedBy(1000)
        return scheduledAt.plus(gap).minus(margin)
    }

    /** First late text, and the first repeat, land one delay after T. */
    fun lateAt(scheduledAt: Instant, delay: Duration): Instant = scheduledAt.plus(delay)

    /**
     * Grid-aligned repeat: T, T+delay, T+2*delay ... so a phone that was asleep catches up to
     * the right slot instead of drifting. Never past the missed cutoff.
     */
    fun nextRepeatAfter(
        scheduledAt: Instant,
        delay: Duration,
        after: Instant,
        missedCutoffAt: Instant,
    ): Instant? {
        val candidate = if (after.isBefore(scheduledAt)) {
            scheduledAt
        } else {
            val delayMs = delay.toMillis().coerceAtLeast(60_000L)
            val elapsed = Duration.between(scheduledAt, after).toMillis()
            scheduledAt.plusMillis((elapsed / delayMs + 1) * delayMs)
        }
        return candidate.takeIf { it.isBefore(missedCutoffAt) }
    }

    fun lateness(scheduledAt: Instant, takenAt: Instant): Duration =
        Duration.between(scheduledAt, takenAt).let { if (it.isNegative) Duration.ZERO else it }

    /**
     * Which dose a photo taken at [now] belongs to. Because the windows scale to the gap, at
     * most one dose can be open at a time, so this is a lookup rather than a guess -- but it
     * still skips doses that are already closed.
     */
    fun doseForPhoto(
        slots: List<DoseSlot>,
        now: Instant,
        zone: ZoneId,
        settings: AppSettings,
        closedIds: Set<String>,
    ): Pair<DoseSlot, Instant>? {
        val candidates = mutableListOf<Pair<DoseSlot, Instant>>()
        for (slot in slots.filter { it.active }) {
            // A dose that is sounding now.
            previousOccurrence(slot, now, zone)?.let { at ->
                val open = now.isBefore(missedCutoffAt(slots, at, zone, settings))
                if (open && DoseEvent.idFor(slot.id, at) !in closedIds) candidates += slot to at
            }
            // A dose whose early window has opened.
            nextOccurrence(slot, now, zone)?.let { at ->
                if (canClearEarly(slots, at, zone, settings, now) &&
                    DoseEvent.idFor(slot.id, at) !in closedIds
                ) {
                    candidates += slot to at
                }
            }
        }
        return candidates.minByOrNull { (_, at) -> Duration.between(at, now).abs().toMillis() }
    }

    /** The first dose of [date], used to time the refill pop-ups. */
    fun firstDoseOf(slots: List<DoseSlot>, date: LocalDate, zone: ZoneId): Instant? =
        slots.filter { it.active }.mapNotNull { occurrenceOn(it, date, zone) }.minOrNull()
}
