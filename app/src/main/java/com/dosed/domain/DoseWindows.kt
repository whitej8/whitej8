package com.dosed.domain

/**
 * How long a dose can be taken for.
 *
 * **One window, the same length either side of the dose time, four hours by default.** A 9:00 PM
 * dose can be taken from 5:00 PM to 1:00 AM, and outside that there is nothing to do but wait for
 * the next one.
 *
 * This replaces the arithmetic that used to derive a window from the gaps between dose times: no
 * lead, no three quarters rule, no early window sized by the neighbour. One number, the same for
 * every dose, which is a thing a person can hold in their head.
 *
 * The cost is stated rather than discovered: **two windows can now overlap**, so two doses can be
 * open at once and one handful could clear either. Dose times close enough for that are warned
 * about when they are set (see [ScheduleWarning]) and allowed anyway.
 */
object DoseWindows {

    data class Settings(
        /** Either side of the dose time. SPEC.md section 13. */
        val windowMinutes: Int = 4 * 60,
    )

    data class Window(
        val minuteOfDay: Int,
        val earlyMinutes: Int,
        val liveMinutes: Int,
    ) {
        val opensAtMinuteOfDay: Int get() = wrap(minuteOfDay - earlyMinutes)
        val closesAtMinuteOfDay: Int get() = wrap(minuteOfDay + liveMinutes)
        val totalMinutes: Int get() = earlyMinutes + liveMinutes
    }

    fun windows(times: List<Int>, settings: Settings = Settings()): List<Window> =
        times.map(::wrap).distinct().sorted().map { window(it, settings) }

    fun windowFor(minuteOfDay: Int, settings: Settings = Settings()): Window =
        window(wrap(minuteOfDay), settings)

    /** Kept for callers that pass the whole schedule; the window no longer depends on it. */
    fun windowFor(minuteOfDay: Int, times: List<Int>, settings: Settings = Settings()): Window =
        windowFor(minuteOfDay, settings)

    private fun window(minuteOfDay: Int, settings: Settings) = Window(
        minuteOfDay = minuteOfDay,
        earlyMinutes = settings.windowMinutes,
        liveMinutes = settings.windowMinutes,
    )

    /**
     * Pairs of dose times whose windows overlap, which is the thing to warn about now that the
     * schedule no longer prevents it. Measured round the ring, so late and early meet.
     */
    fun overlapping(times: List<Int>, settings: Settings = Settings()): List<Pair<Int, Int>> {
        val sorted = times.map(::wrap).distinct().sorted()
        val found = mutableListOf<Pair<Int, Int>>()
        for (index in sorted.indices) {
            for (other in index + 1 until sorted.size) {
                if (gapBetween(sorted[index], sorted[other]) < settings.windowMinutes * 2) {
                    found += sorted[index] to sorted[other]
                }
            }
        }
        return found
    }

    /** The shortest distance between two times of day, going either way round the clock. */
    fun gapBetween(one: Int, other: Int): Int {
        val forward = wrap(other - one)
        return minOf(forward, MINUTES_IN_DAY - forward)
    }

    private fun wrap(minute: Int): Int =
        ((minute % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

    const val MINUTES_IN_DAY = 24 * 60
}
