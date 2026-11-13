package com.pillcheck.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Every scheduled dose runs the same timeline:
 *
 * ```
 * T-60      early window opens; she can clear the dose from here
 * T         reminder sounds: Take now / Delay / Take at home
 * T+delay   reminder sounds again   AND   the watcher phone alerts
 * T+2*delay reminder sounds again   (watcher does not re-alert unless escalation is on)
 * ...       until a pill photo clears it
 * ```
 *
 * Both phones compute this independently from the same synced schedule, so the watcher alert
 * does not depend on the patient phone being awake, charged or online.
 *
 * Pure functions, no Android types: this is the part that has to be right.
 */
object DoseTimeline {

    /** The instant this slot fires on [date], or null if the slot does not run that day. */
    fun occurrenceOn(slot: DoseSlot, date: LocalDate, zone: ZoneId): Instant? {
        if (!slot.active) return null
        if (date.dayOfWeek !in slot.daysOfWeek) return null
        return date.atTime(slot.timeOfDay).atZone(zone).toInstant()
    }

    /**
     * First firing at or after [from]. Searches eight days so a slot that runs on a single
     * weekday still resolves.
     */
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

    /** Most recent firing at or before [at], used to decide which slot a photo belongs to. */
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

    fun occurrencesBetween(
        slot: DoseSlot,
        from: Instant,
        to: Instant,
        zone: ZoneId,
    ): List<Instant> {
        val out = mutableListOf<Instant>()
        var cursor = from
        while (true) {
            val next = nextOccurrence(slot, cursor, zone) ?: break
            if (next.isAfter(to)) break
            out += next
            cursor = next.plusMillis(1)
        }
        return out
    }

    /** The household delay, unless the slot overrides it. */
    fun alertDelay(slot: DoseSlot, settings: HouseholdSettings): Duration {
        val minutes = slot.alertDelayOverrideMinutes?.let(HouseholdSettings::clampAlertDelay)
            ?: settings.alertDelayMinutes
        return Duration.ofMinutes(minutes.toLong())
    }

    fun earlyWindowOpensAt(slot: DoseSlot, scheduledAt: Instant): Instant =
        scheduledAt.minusSeconds(slot.earlyWindowMinutes * 60L)

    fun canClearEarly(slot: DoseSlot, scheduledAt: Instant, now: Instant): Boolean =
        !now.isBefore(earlyWindowOpensAt(slot, scheduledAt))

    /** The watcher phone's own timer. Fires once per slot unless escalation is enabled. */
    fun watcherAlertAt(scheduledAt: Instant, delay: Duration): Instant = scheduledAt.plus(delay)

    /** Second escalation, when the dose is still not logged one more delay later. */
    fun watcherEscalationAt(scheduledAt: Instant, delay: Duration): Instant =
        scheduledAt.plus(delay.multipliedBy(2))

    /** Latest a "Take at home" hold can run before it closes out regardless of arrival. */
    fun hardDeadlineAt(slot: DoseSlot, scheduledAt: Instant): Instant =
        scheduledAt.plusSeconds(slot.hardDeadlineMinutes * 60L)

    /**
     * Grid-aligned repeat: T, T+delay, T+2*delay ... Used when the reminder was ignored, so a
     * phone that was asleep catches up to the right slot instead of drifting.
     */
    fun nextRepeatAfter(scheduledAt: Instant, delay: Duration, after: Instant): Instant {
        if (after.isBefore(scheduledAt)) return scheduledAt
        val delayMs = delay.toMillis().coerceAtLeast(60_000L)
        val elapsed = Duration.between(scheduledAt, after).toMillis()
        val steps = elapsed / delayMs + 1
        return scheduledAt.plusMillis(steps * delayMs)
    }

    /**
     * How late a dose was when it was finally cleared, as the watcher follow-up reports it.
     */
    fun lateness(scheduledAt: Instant, loggedAt: Instant): Duration =
        Duration.between(scheduledAt, loggedAt).let { if (it.isNegative) Duration.ZERO else it }

    /**
     * Which slot a photo taken at [now] should clear. A photo can only satisfy one slot, so
     * when two slots sit close together the one nearest to [now] whose early window is open
     * wins, and an already-cleared slot is skipped.
     *
     * @param clearedIds ids of dose events already cleared, as [DoseEvent.idFor] builds them.
     */
    fun slotForPhoto(
        slots: List<DoseSlot>,
        now: Instant,
        zone: ZoneId,
        settings: HouseholdSettings,
        clearedIds: Set<String>,
    ): Pair<DoseSlot, Instant>? {
        val candidates = mutableListOf<Pair<DoseSlot, Instant>>()
        for (slot in slots.filter { it.active }) {
            val delay = alertDelay(slot, settings)
            // Open doses from the recent past: still sounding, so still clearable.
            previousOccurrence(slot, now, zone)?.let { at ->
                val stillOpen = now.isBefore(hardDeadlineAt(slot, at).plus(delay))
                if (stillOpen && DoseEvent.idFor(slot.id, at) !in clearedIds) candidates += slot to at
            }
            // Upcoming dose inside its early window.
            nextOccurrence(slot, now, zone)?.let { at ->
                if (canClearEarly(slot, at, now) && DoseEvent.idFor(slot.id, at) !in clearedIds) {
                    candidates += slot to at
                }
            }
        }
        return candidates.minByOrNull { (_, at) ->
            Duration.between(at, now).abs().toMillis()
        }
    }
}
