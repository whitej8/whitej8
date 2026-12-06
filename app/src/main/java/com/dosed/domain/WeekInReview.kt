package com.dosed.domain

/**
 * The past week in one sentence, for the caregiver's text.
 *
 * "9:00 AM dose missed" is true and nearly useless on its own: somebody reading it in another
 * house cannot tell a bad morning from a bad month, which is the only thing that decides whether
 * they pick up the phone (user, 2026-12-05). So the missed-dose text carries the week behind it:
 * "In the past week Marita took all meds on time", or "Marita missed 5 doses and took 5 on time
 * over the past week".
 *
 * Seven days back from the dose that was missed, counted off the log, and the dose being reported
 * is in the count: it is already closed as missed by the time the text is built, and a tally that
 * left it out would disagree with the first half of its own message.
 *
 * Pure Kotlin, so the wording is tested rather than discovered in somebody's inbox.
 */
object WeekInReview {

    const val DAYS = 7

    const val MILLIS: Long = DAYS * 24L * 60L * 60L * 1000L

    /**
     * What the week came to.
     *
     * Three buckets rather than two, because a dose recorded late is neither: the pills went in,
     * so calling it missed is wrong, and they went in hours after the alarm, so calling it on
     * time is wrong too. It is said only when there is one to say.
     */
    data class Tally(val onTime: Int = 0, val late: Int = 0, val missed: Int = 0) {
        val recorded: Int get() = onTime + late + missed
    }

    fun of(statuses: List<DoseStatus>): Tally = Tally(
        onTime = statuses.count { it.isDosed },
        late = statuses.count { it == DoseStatus.RECORDED_LATE },
        missed = statuses.count { it == DoseStatus.MISSED },
    )

    /**
     * The sentence, or null when there is no week to report.
     *
     * Null for an empty log: a first-week user who misses a dose should not be told "Marita took
     * 0 on time", which reads as an accusation built out of nothing.
     */
    fun sentence(who: String, tally: Tally?): String? {
        if (tally == null || tally.recorded == 0) return null
        if (tally.missed == 0 && tally.late == 0) {
            return "In the past week $who took all meds on time."
        }

        val parts = buildList {
            if (tally.missed > 0) add("$who missed ${doses(tally.missed)}")
            if (tally.late > 0) add("took ${tally.late} late")
            add(if (tally.onTime > 0) "took ${tally.onTime} on time" else "took none on time")
        }
        return join(parts) + " over the past week."
    }

    private fun doses(count: Int): String = if (count == 1) "1 dose" else "$count doses"

    /** "a and b", or "a, b, and c": the last one is joined with "and" however many there are. */
    private fun join(parts: List<String>): String = when (parts.size) {
        1 -> parts.first()
        2 -> "${parts[0]} and ${parts[1]}"
        else -> parts.dropLast(1).joinToString(", ") + ", and " + parts.last()
    }
}
