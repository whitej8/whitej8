package com.dosed.domain

/**
 * Dose times spread evenly through the day, and whether they already are.
 *
 * Two doses belong twelve hours apart, three eight, four six. That is what the gap between doses
 * is for: an even day is the one that keeps every dose window apart from its neighbours
 * (SPEC.md section 3), and it is also the easiest day to remember.
 *
 * The app proposes it and never imposes it. Moving one time by hand is a deliberate act, so the
 * other times stay where they are and the offer to even them up is a prompt with a button, not a
 * silent rearrangement behind the person doing it (user, 2026-12-02).
 */
object EvenSplit {

    const val MINUTES_IN_DAY = 24 * 60

    /**
     * [count] times across the day from [anchorMinuteOfDay], evenly spaced.
     *
     * It anchors on a time that was actually chosen rather than on an hour the app invented,
     * which is why the anchor is a parameter and not a constant.
     */
    fun evenlyFrom(anchorMinuteOfDay: Int, count: Int): List<Int> {
        if (count <= 1) return listOf(wrap(anchorMinuteOfDay))
        val gap = MINUTES_IN_DAY / count
        return (0 until count).map { wrap(anchorMinuteOfDay + it * gap) }
    }

    /**
     * Whether these times are already evenly spaced, to the minute.
     *
     * Measured round the clock, so 09:00 and 21:00 are even and 09:00 and 20:00 are not. Fewer
     * than two times is even by default: there is nothing to space.
     */
    fun isEven(minutes: List<Int>): Boolean {
        val times = minutes.map(::wrap).distinct().sorted()
        if (times.size < 2) return true
        val gaps = times.indices.map { index ->
            val next = times[(index + 1) % times.size]
            wrap(next - times[index]).let { if (it == 0) MINUTES_IN_DAY else it }
        }
        return gaps.distinct().size == 1
    }

    /**
     * The even day to offer in place of [minutes], or null when there is nothing to offer:
     * fewer than two times, or they are even already.
     *
     * Anchored on the earliest time, so the morning stays where it is and the rest of the day
     * moves to meet it.
     */
    fun offerFor(minutes: List<Int>): List<Int>? {
        val times = minutes.map(::wrap).distinct().sorted()
        if (times.size < 2 || isEven(times)) return null
        return evenlyFrom(times.first(), times.size)
    }

    private fun wrap(minute: Int): Int = ((minute % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY
}
