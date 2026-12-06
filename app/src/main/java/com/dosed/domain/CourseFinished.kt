package com.dosed.domain

/**
 * A course that ended with the dose just taken, and the one place it is ever mentioned.
 *
 * **This is the whole of the announcement.** It is said on the success screen of the final dose
 * and nowhere else: no notification afterwards, no banner on Today, no message to the caregiver.
 * The medicine simply stops being part of the dose from the next day, having said so once at the
 * moment it was true (user, 2026-12-02).
 *
 * Said at the last dose of the final day rather than the first, because an earlier dose of that
 * day is not the last one and saying so then would be wrong.
 */
data class CourseFinished(val name: String, val days: Int) {

    /** Plain, and in the past tense: it is already done. */
    fun wording(): String = "$name: that was the last dose of the $days day course."
}
