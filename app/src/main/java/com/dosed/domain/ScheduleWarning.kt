package com.dosed.domain

/**
 * What to say when two dose times are close enough that their windows overlap.
 *
 * With one window either side of every dose time, two times this close are not merely crowded:
 * **both doses are open at the same time**, so one handful could clear either of them and a dose
 * could be taken twice. That is the risk worth naming, and it is named rather than hinted at.
 *
 * The person may always confirm. A schedule the app refuses to accept is a schedule that gets
 * kept on paper instead (SPEC.md section 8).
 */
object ScheduleWarning {

    fun crowding(
        newMinuteOfDay: Int,
        existing: List<Int>,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): String? {
        val others = existing.map(::wrap).distinct().filterNot { it == wrap(newMinuteOfDay) }
        if (others.isEmpty()) return null

        val new = wrap(newMinuteOfDay)
        val nearest = others.minByOrNull { DoseWindows.gapBetween(it, new) } ?: return null
        val gap = DoseWindows.gapBetween(nearest, new)
        if (gap >= settings.windowMinutes * 2) return null

        val overlap = (settings.windowMinutes * 2) - gap
        return "Both doses would be open at the same time. " +
            "${DoseTimeFormat.label(nearest)} and ${DoseTimeFormat.label(new)} are " +
            "${spell(gap)} apart, so their windows overlap for ${spell(overlap)} and one " +
            "handful could clear either of them."
    }

    /** The headline above it, short enough to read at a glance. */
    fun headline(
        newMinuteOfDay: Int,
        existing: List<Int>,
        settings: DoseWindows.Settings = DoseWindows.Settings(),
    ): String? {
        val others = existing.map(::wrap).distinct().filterNot { it == wrap(newMinuteOfDay) }
        val nearest = others.minByOrNull { DoseWindows.gapBetween(it, wrap(newMinuteOfDay)) }
            ?: return null
        val gap = DoseWindows.gapBetween(nearest, wrap(newMinuteOfDay))
        if (gap >= settings.windowMinutes * 2) return null
        return "${spell(gap)} apart"
    }

    private fun spell(minutes: Int): String = when {
        minutes < 60 -> "$minutes minute${if (minutes == 1) "" else "s"}"
        minutes % 60 == 0 -> "${minutes / 60} hour${if (minutes == 60) "" else "s"}"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    private fun wrap(minute: Int): Int =
        ((minute % DoseWindows.MINUTES_IN_DAY) + DoseWindows.MINUTES_IN_DAY) %
            DoseWindows.MINUTES_IN_DAY
}
