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
     * The day this prescription stops being valid, and **only when the export stated one**: an
     * expiry, or the date the refills lapse.
     *
     * Supply arithmetic may never fill this in. A chronic medicine dispensed thirty days at a
     * time and quietly renewed looks identical to a finished course, so a computed date would
     * switch off a live reminder (SPEC.md section 8). Null means the app has no opinion, which is
     * the ordinary case and never ends anything.
     */
    val endsOn: LocalDate? = null,
    /** Switched off by hand. Outranks having no end date. */
    val active: Boolean = true,
) {

    /** The end date itself is still a day it is taken, so a course lapses the day after it. */
    fun lapsedOn(date: LocalDate): Boolean = endsOn?.let { date.isAfter(it) } ?: false

    fun activeOn(date: LocalDate): Boolean = active && !lapsedOn(date)
}
