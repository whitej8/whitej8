package com.dosed.domain

import java.time.LocalDate

/**
 * A medicine, as the rules work on it: no Android, no database, no annotations.
 *
 * The one rule that lives here is **when a course has ended**, and it is here rather than at the
 * call sites because both halves of it matter equally. A reminder that keeps firing for a medicine
 * nobody has any more is an alarm that cannot be cleared. A reminder that stops for one still
 * being taken is a missed dose.
 */
data class Medicine(
    val id: Long,
    val name: String,
    val strength: String,
    val form: MedicationForm = MedicationForm.UNKNOWN,
    /** Whether the check expects to see it in the photo. SPEC.md sections 5 and 8. */
    val requiresImage: Boolean = true,
    /**
     * The day this prescription stops being valid, and **only when the export stated one**: a
     * "Prescription expired on ..." line and nothing else.
     *
     * Neither supply arithmetic nor a refill-by date may fill this in. A chronic medicine
     * dispensed thirty days at a time and quietly renewed looks identical to a finished course,
     * so a computed date would switch off a live reminder (SPEC.md section 8). Null means the app
     * has no opinion, which is the ordinary case and never ends anything.
     */
    val endsOn: LocalDate? = null,
    /**
     * The number of days the prescription says to take it for, when it says so in words: "for 10
     * days". Null is the ordinary case and means it does not end.
     *
     * Most medicines do not end. The ones that do say so explicitly, and nothing else is allowed
     * to decide it: a day supply is how much was dispensed, not how long the course runs
     * (user, 2026-12-02).
     */
    val courseDays: Int? = null,
    /**
     * Day one of that course: the day the first dose of it was actually taken, not the day the
     * prescription was written.
     *
     * A course that has not been started yet has no end, which is why this is separate from
     * [courseDays]. Counting from the written date would finish a course that was never begun,
     * and on a real export that date can be a year old.
     */
    val courseStartedOn: LocalDate? = null,
    /**
     * The day the refills on this prescription lapse, when the export says so: "3 refills before
     * December 1, 2026".
     *
     * It ends nothing. It is here so the app can say in advance that a repeat has to be
     * collected, and for no other purpose: once it is past, nothing is said about it at all
     * (user, 2026-12-02).
     */
    val refillsBy: LocalDate? = null,
    /** Switched off by hand. Outranks having no end date. */
    val active: Boolean = true,
) {

    /** The end date itself is still a day it is taken, so a course lapses the day after it. */
    fun lapsedOn(date: LocalDate): Boolean = endsOn?.let { date.isAfter(it) } ?: false

    /**
     * The last day of the stated course, or null: no course stated, or not started yet.
     *
     * Ten days starting on the 1st ends on the 10th, not the 11th: day one is a day of the
     * course.
     */
    fun courseEndsOn(): LocalDate? {
        val days = courseDays?.takeIf { it > 0 } ?: return null
        val started = courseStartedOn ?: return null
        return started.plusDays((days - 1).toLong())
    }

    /** Which day of the course [date] is, counting from one. Null when there is no course on. */
    fun courseDayOn(date: LocalDate): Int? {
        val started = courseStartedOn ?: return null
        if (courseDays == null || date.isBefore(started)) return null
        return (date.toEpochDay() - started.toEpochDay() + 1).toInt()
    }

    /** The final day of the course: the day the last dose of it is taken. */
    fun isLastCourseDayOn(date: LocalDate): Boolean = courseEndsOn() == date

    /** Past the end of the course, which is the day after the last one. */
    fun courseFinishedBy(date: LocalDate): Boolean =
        courseEndsOn()?.let { date.isAfter(it) } ?: false

    /**
     * Whether it is reminded about on [date].
     *
     * Switched off by hand, lapsed by a stated expiry, or past the end of a stated course: in
     * each case it leaves the dose, and in the last case the final dose of it said so at the
     * time. Nothing is said afterwards (user, 2026-12-02).
     */
    fun activeOn(date: LocalDate): Boolean =
        active && !lapsedOn(date) && !courseFinishedBy(date)
}
