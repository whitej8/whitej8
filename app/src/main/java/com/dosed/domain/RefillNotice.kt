package com.dosed.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The one thing said about a refill-by date, and when.
 *
 * A prescription's refills lapse on a date the export states. That date ends nothing: the
 * medicine goes on being taken and goes on being reminded about. What it affects is the
 * pharmacy, and the useful moment to say so is **before** it passes, while there is still time
 * to collect the repeat or get a new prescription written.
 *
 * So the rule is one-sided on purpose. Ahead of the date, inside the lead time: said once, on
 * Today, as part of normal operation. On or after it: nothing at all, ever. A notice that a date
 * passed two months ago is noise on a screen whose whole job is the next dose, and the person
 * asked for it not to be there (user, 2026-12-02).
 *
 * Nothing here appears during an import. An import is a page of medicines being checked against
 * a prescription, and a pharmacy errand in the middle of it is an interruption, not news.
 */
object RefillNotice {

    /** How long before the date to start saying so. Two weeks: time to order and collect. */
    const val LEAD_DAYS = 14L

    private val SHOWN: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.US)

    /**
     * Days from [today] until the refills lapse, or null when there is nothing to say: no date,
     * the date is further off than [leadDays], or it has already passed.
     *
     * Zero means today is the last day.
     */
    fun daysLeft(refillsBy: LocalDate?, today: LocalDate, leadDays: Long = LEAD_DAYS): Int? {
        val date = refillsBy ?: return null
        if (date.isBefore(today)) return null
        val days = date.toEpochDay() - today.toEpochDay()
        return if (days <= leadDays) days.toInt() else null
    }

    /** The line itself: what runs out, when, and what it is about. */
    fun wording(name: String, refillsBy: LocalDate, daysLeft: Int): String = when {
        daysLeft == 0 -> "$name: today is the last day to collect a refill."
        daysLeft == 1 -> "$name: tomorrow is the last day to collect a refill."
        else -> "$name: refills last until ${SHOWN.format(refillsBy)}, $daysLeft days away."
    }

    /** What to do about it, in the words of the errand rather than the app. */
    fun detail(): String =
        "After that the pharmacy needs a new prescription before it can be filled again. " +
            "Nothing changes about taking it."
}
