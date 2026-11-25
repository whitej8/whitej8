package com.dosed.domain

/**
 * The five messages, and only these five.
 *
 * Every one of them says who it is about in its first words, because a caregiver may be looking
 * after more than one person and "9:00 AM dose missed" tells them a dose was missed without
 * telling them whose (SPEC.md section 6).
 *
 * Removed on purpose and not to be added back: the late text at T plus the delay, the taken-late
 * follow-up, the partial-dose text and the two-wrong-photos text. A dose that is merely late is
 * not yet a problem, and the previous build sent four messages where one was wanted.
 *
 * Pure Kotlin, so the wording is tested rather than discovered in someone's inbox.
 */
object CaregiverMessages {

    /** Where the channel has a subject, which MMS does and a plain text does not. */
    fun subject(name: String): String = "Dosed: ${name.ifBlank { "your person" }}"

    private fun who(name: String): String = name.ifBlank { "Your person" }

    /**
     * The override. The check's own words follow, and the correction that was offered at the
     * camera does not: telling someone in another house to put one back is an instruction they
     * cannot act on.
     */
    fun clearedWithoutPassingCheck(name: String, doseTime: String, verdict: String?): String =
        buildString {
            append("${who(name)}: $doseTime dose cleared without a passing check")
            if (verdict.isNullOrBlank()) append(".") else append(". $verdict")
        }

    fun clearedWithNoPhoto(name: String, doseTime: String): String =
        "${who(name)}: $doseTime dose cleared, no photo, camera unavailable."

    fun doseMissed(name: String, doseTime: String): String =
        "${who(name)}: $doseTime dose missed."

    fun stillAway(name: String, doseTime: String, hours: Int): String =
        "${who(name)}: $doseTime dose not taken, $hours hours, still out."

    fun needsReordering(name: String, medicine: String, leftInBottle: Int): String =
        "${who(name)}: $medicine, $leftInBottle left in the bottle."
}
