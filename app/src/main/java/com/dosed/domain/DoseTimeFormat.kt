package com.dosed.domain

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How a dose time is written, everywhere it is written: "9:00 AM".
 *
 * One place, because the same string is the dose time's name on the schedule, the title on the
 * dose screen, the first words of an alarm and part of a caregiver message, and those drifting
 * apart would mean a text that names a dose time the app does not show anywhere.
 */
object DoseTimeFormat {

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun label(minuteOfDay: Int): String =
        CLOCK.format(LocalTime.of(minuteOfDay.floorMod() / 60, minuteOfDay.floorMod() % 60))

    /** A dose time as a heading: "9:00 PM Dose", so a time of day cannot be read as a length. */
    fun heading(minuteOfDay: Int): String = "${label(minuteOfDay)} Dose"

    /**
     * A length of time, written so it cannot be mistaken for a clock time: "3:42" is three hours
     * and forty-two minutes, and it is only ever shown next to a word that says so ("in 3:42",
     * "3:42 remaining").
     *
     * Rounded up, because a countdown that says 0:00 while there is still time left to take the
     * dose is the one rounding error that matters here.
     */
    fun countdown(millis: Long): String {
        val totalMinutes = ((millis + 59_999L) / 60_000L).coerceAtLeast(0L)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d", hours, minutes)
        } else {
            String.format(Locale.US, "0:%02d", minutes)
        }
    }

    /** The same length in words, for a sentence rather than a figure. */
    fun spellDuration(minutes: Int): String = when {
        minutes < 60 -> "$minutes minute${if (minutes == 1) "" else "s"}"
        minutes % 60 == 0 -> "${minutes / 60} hour${if (minutes == 60) "" else "s"}"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    private fun Int.floorMod(): Int = ((this % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

    const val MINUTES_IN_DAY = 24 * 60
}
