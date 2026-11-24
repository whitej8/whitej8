package com.dosed.domain

/**
 * How long each dose stays live, worked out from the gaps between dose times.
 *
 * **Every dose time carries equal weight.** The day is a ring of dose times, each sized by its
 * neighbours, and the gap that sizes the first dose of a day is the one back to the last dose of
 * the day before. There is no anchor dose and no special case (SPEC.md section 3).
 *
 * The cutoff is measured back from the **next** dose, not forward from this one. That is what lets
 * the window stretch to fit the schedule instead of imposing one shape on every prescription.
 *
 * Pure Kotlin, and the worked examples in section 3 are the tests.
 */
object DoseWindows {

    /** Defaults from SPEC.md section 13. Every one of them is a setting. */
    data class Settings(
        /** Missed this long before the next dose, when the gap is at least this. */
        val leadMinutes: Int = 4 * 60,
        /** The floor a dose always gets, however close the next one is. */
        val minimumLiveMinutes: Int = 15,
        /** A quarter of the gap back, up to this. */
        val earlyCapMinutes: Int = 60,
    )

    data class Window(
        val minuteOfDay: Int,
        /** How long before the dose time it can be cleared from. */
        val earlyMinutes: Int,
        /** How long after the dose time it closes as Missed. */
        val liveMinutes: Int,
    ) {
        val opensAtMinuteOfDay: Int get() = wrap(minuteOfDay - earlyMinutes)
        val closesAtMinuteOfDay: Int get() = wrap(minuteOfDay + liveMinutes)
    }

    /**
     * The windows for a day's dose times, in the order given.
     *
     * [times] are minutes from midnight. One dose time is a ring of one: its gap to the next is
     * the whole day, which is why a once-daily medicine gets twenty hours rather than a special
     * case.
     */
    fun windows(times: List<Int>, settings: Settings = Settings()): List<Window> {
        if (times.isEmpty()) return emptyList()
        val sorted = times.map(::wrap).distinct().sorted()

        return sorted.mapIndexed { index, minuteOfDay ->
            val gapToNext = gapAfter(sorted, index)
            val gapFromPrevious = gapBefore(sorted, index)
            Window(
                minuteOfDay = minuteOfDay,
                earlyMinutes = earlyWindow(gapFromPrevious, settings),
                liveMinutes = liveWindow(gapToNext, settings),
            )
        }
    }

    /** The window one dose time would get, as the schedule stands. */
    fun windowFor(minuteOfDay: Int, times: List<Int>, settings: Settings = Settings()): Window {
        val all = (times + minuteOfDay).map(::wrap).distinct()
        return windows(all, settings).first { it.minuteOfDay == wrap(minuteOfDay) }
    }

    /**
     * How long a dose stays live, measured back from the next dose.
     *
     * At least the lead: that long before the next dose. Less than the lead: three quarters of
     * the gap, which is the same rule as the next dose's early window seen from the other end, so
     * the two meet and never overlap. One photo can never clear two doses.
     */
    private fun liveWindow(gapToNext: Int, settings: Settings): Int {
        val fromLead = if (gapToNext >= settings.leadMinutes) {
            gapToNext - settings.leadMinutes
        } else {
            gapToNext * 3 / 4
        }
        // Never past the next dose's own opening, and never shorter than the floor. The floor
        // wins, because a dose nobody can clear because its window shut before they reached the
        // camera is worse than two windows that touch.
        val untilNextOpens = gapToNext - earlyWindow(gapToNext, settings)
        return maxOf(minOf(fromLead, untilNextOpens), settings.minimumLiveMinutes)
    }

    /** A quarter of the gap back to the previous dose, capped. */
    private fun earlyWindow(gapFromPrevious: Int, settings: Settings): Int =
        minOf(gapFromPrevious / 4, settings.earlyCapMinutes)

    private fun gapAfter(sorted: List<Int>, index: Int): Int {
        if (sorted.size == 1) return MINUTES_IN_DAY
        val next = sorted[(index + 1) % sorted.size]
        return wrapPositive(next - sorted[index])
    }

    private fun gapBefore(sorted: List<Int>, index: Int): Int {
        if (sorted.size == 1) return MINUTES_IN_DAY
        val previous = sorted[(index - 1 + sorted.size) % sorted.size]
        return wrapPositive(sorted[index] - previous)
    }

    private fun wrap(minute: Int): Int =
        ((minute % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

    /** A gap of zero is a whole day round the ring, not no time at all. */
    private fun wrapPositive(minutes: Int): Int {
        val wrapped = wrap(minutes)
        return if (wrapped == 0) MINUTES_IN_DAY else wrapped
    }

    const val MINUTES_IN_DAY = 24 * 60
}
