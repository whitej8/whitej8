package com.dosed.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * When each dose happens, and what is live right now.
 *
 * The day is a ring of dose times and this turns that ring into actual moments: the instant a
 * dose is due, the instant it can first be cleared from, and the instant it closes as Missed
 * (SPEC.md section 3). Pure Kotlin, so the arithmetic that decides whether an alarm fires is
 * testable without a phone.
 */
object DoseSchedule {

    /** A dose time as the scheduler needs it. Days are a bitmask, bit 0 Monday. */
    data class SlotSpec(
        val id: Long,
        val minuteOfDay: Int,
        val daysOfWeek: Int = EVERY_DAY,
    ) {
        fun fallsOn(date: LocalDate): Boolean =
            daysOfWeek shr (date.dayOfWeek.value - 1) and 1 == 1
    }

    /** One occurrence of one dose time, on one day. */
    data class Occurrence(
        val slotId: Long,
        val dueAt: Instant,
        /** From here it can be cleared, which is before it is due. */
        val opensAt: Instant,
        /** Here it closes as Missed, measured back from the next dose. */
        val closesAt: Instant,
    ) {
        fun isLiveAt(now: Instant): Boolean = now >= opensAt && now < closesAt
        fun isPastAt(now: Instant): Boolean = now >= closesAt
    }

    /**
     * When an open dose closes as Missed.
     *
     * [storedCutoffUtcMillis] is what was written when the dose opened, and it wins: the window
     * a dose was opened under is the window it is judged by, so changing the setting at lunchtime
     * does not move a cutoff that is already running.
     *
     * **When there is no stored cutoff, one is computed here rather than the dose being skipped.**
     * The row that holds it is deleted when a dose closes and is written separately from the
     * event itself, so it can be missing; and a dose whose cutoff cannot be found used to stay
     * open for ever, which left Today offering a dose from days ago and the caregiver never told
     * it was missed (audit, 2026-11-30).
     */
    fun missedCutoff(
        scheduledUtcMillis: Long,
        storedCutoffUtcMillis: Long?,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): Long = storedCutoffUtcMillis
        ?: (scheduledUtcMillis + settings.windowMinutes * 60_000L)

    const val EVERY_DAY = 0b1111111

    /**
     * Every occurrence from the day before [around] to the day after, which is enough to answer
     * what is live now and what happens next: no window is longer than a day, because a dose
     * Every dose carries the same window either side of its time, so two close dose times can
     * both be open at once; that is warned about when the times are set, not prevented here.
     */
    fun occurrences(
        slots: List<SlotSpec>,
        around: Instant,
        zone: ZoneId,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): List<Occurrence> {
        if (slots.isEmpty()) return emptyList()

        // Window sizes come from the ring of times, not from the calendar: a dose is sized by its
        // neighbours whichever day they fall on.
        val windows = DoseWindows.windows(slots.map { it.minuteOfDay }, settings)
            .associateBy { it.minuteOfDay }

        val today = around.atZone(zone).toLocalDate()
        return (-1..1).flatMap { offset ->
            val date = today.plusDays(offset.toLong())
            slots.filter { it.fallsOn(date) }.mapNotNull { slot ->
                val window = windows[slot.minuteOfDay] ?: return@mapNotNull null
                val due = date.atStartOfDay(zone).plusMinutes(slot.minuteOfDay.toLong()).toInstant()
                Occurrence(
                    slotId = slot.id,
                    dueAt = due,
                    opensAt = due.minusSeconds(window.earlyMinutes * 60L),
                    closesAt = due.plusSeconds(window.liveMinutes * 60L),
                )
            }
        }.sortedBy { it.dueAt }
    }

    /**
     * What can be cleared right now. More than one when two dose times are closer together than
     * two windows, which the schedule screen warns about and allows.
     */
    fun live(
        slots: List<SlotSpec>,
        now: Instant,
        zone: ZoneId,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): List<Occurrence> = occurrences(slots, now, zone, settings).filter { it.isLiveAt(now) }

    /** The next dose due after [now], which is what the ongoing alarm counts towards. */
    fun nextDue(
        slots: List<SlotSpec>,
        now: Instant,
        zone: ZoneId,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): Occurrence? = occurrences(slots, now, zone, settings).firstOrNull { it.dueAt > now }

    /**
     * The next moment the app has to wake up for: a dose opening, a dose becoming due, or a dose
     * closing as Missed. The receiver recomputes everything when it fires, so one alarm at a time
     * is enough and nothing drifts out of step with the schedule.
     */
    fun nextWake(
        slots: List<SlotSpec>,
        now: Instant,
        zone: ZoneId,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): Instant? = occurrences(slots, now, zone, settings)
        .flatMap { listOf(it.opensAt, it.dueAt, it.closesAt) }
        .filter { it > now }
        .minOrNull()

    /**
     * When the alarm should sound again, anchored to the dose time and never to "now".
     *
     * A phone asleep until 10:50 with a 9:00 dose and a ten minute repeat fires at 11:00, not at
     * 11:20. Null once the repeat would fall past the cutoff: the dose closes instead.
     */
    fun nextRepeat(occurrence: Occurrence, now: Instant, repeatMinutes: Int): Instant? {
        val step = repeatMinutes.coerceAtLeast(MINIMUM_REPEAT_MINUTES) * 60L
        if (now < occurrence.dueAt) return occurrence.dueAt
        val elapsed = now.epochSecond - occurrence.dueAt.epochSecond
        val next = occurrence.dueAt.plusSeconds(((elapsed / step) + 1) * step)
        return next.takeIf { it < occurrence.closesAt }
    }

    /**
     * Ten minutes is a floor, not a preference: `setExactAndAllowWhileIdle` is throttled in Doze
     * to roughly one firing per app every nine minutes, so a shorter repeat is a number the app
     * cannot honour (SPEC.md section 3).
     */
    const val MINIMUM_REPEAT_MINUTES = 10
}
