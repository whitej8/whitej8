package com.dosed.domain

/**
 * What to say when a dose time would crowd its neighbour.
 *
 * The person may always confirm: a schedule the app refuses to accept is a schedule that gets
 * kept on paper instead. So this states the consequence worked out from section 3's own
 * arithmetic rather than objecting in the abstract, and then gets out of the way (SPEC.md
 * section 8).
 */
object ScheduleWarning {

    /**
     * Warn below an hour, because that is where the windows begin to touch and where the minimum
     * live window starts to bind. Section 20 holds this open; this is the proposed value.
     */
    const val WARN_BELOW_MINUTES = 60

    fun crowding(
        newMinuteOfDay: Int,
        existing: List<Int>,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): String? {
        val others = existing.map(::wrap).distinct().filterNot { it == wrap(newMinuteOfDay) }
        if (others.isEmpty()) return null

        val new = wrap(newMinuteOfDay)
        val all = (others + new).sorted()
        val index = all.indexOf(new)
        val previous = all[(index - 1 + all.size) % all.size]
        val next = all[(index + 1) % all.size]

        val gapBefore = ringGap(previous, new)
        val gapAfter = ringGap(new, next)
        if (minOf(gapBefore, gapAfter) >= WARN_BELOW_MINUTES) return null

        val windows = DoseWindows.windows(all, settings)
        return if (gapBefore <= gapAfter) {
            val squeezed = windows.first { it.minuteOfDay == previous }
            "That is ${minutes(gapBefore)} after the ${DoseTimeFormat.label(previous)} dose. " +
                "The ${DoseTimeFormat.label(previous)} dose would get a " +
                "${span(squeezed.liveMinutes)} window, and would close exactly as " +
                "${DoseTimeFormat.label(new)} opens."
        } else {
            val squeezed = windows.first { it.minuteOfDay == new }
            "That is ${minutes(gapAfter)} before the ${DoseTimeFormat.label(next)} dose, so " +
                "${DoseTimeFormat.label(new)} would get a ${span(squeezed.liveMinutes)} window."
        }
    }

    private fun minutes(value: Int): String = when {
        value < 60 -> "$value minute${if (value == 1) "" else "s"}"
        value % 60 == 0 -> "${value / 60} hour${if (value == 60) "" else "s"}"
        else -> "${value / 60} h ${value % 60} min"
    }

    /** The same length used before a noun: "a 30 minute window", never "a 30 minutes window". */
    private fun span(value: Int): String = when {
        value < 60 -> "$value minute"
        value % 60 == 0 -> "${value / 60} hour"
        else -> "${value / 60} h ${value % 60} min"
    }

    private fun ringGap(from: Int, to: Int): Int {
        val gap = wrap(to - from)
        return if (gap == 0) DoseWindows.MINUTES_IN_DAY else gap
    }

    private fun wrap(minute: Int): Int =
        ((minute % DoseWindows.MINUTES_IN_DAY) + DoseWindows.MINUTES_IN_DAY) %
            DoseWindows.MINUTES_IN_DAY
}
