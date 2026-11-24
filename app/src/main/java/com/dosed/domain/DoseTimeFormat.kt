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

    private fun Int.floorMod(): Int = ((this % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

    const val MINUTES_IN_DAY = 24 * 60
}
