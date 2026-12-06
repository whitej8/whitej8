package com.dosed.domain

/**
 * What the caregiver can be told.
 *
 * Every one of them says who it is about in its first words, because a caregiver may be looking
 * after more than one person and "9:00 AM dose missed" tells them a dose was missed without
 * telling them whose (SPEC.md section 6). **The name is asked for during setup**, on the step
 * that takes the caregiver's number, so these go out with a name on them (user, 2026-12-05).
 * "Your person" is a last resort for a caregiver added before that step existed, not the
 * ordinary case.
 *
 * Removed on purpose and not to be added back: the late text at T plus the delay, the taken-late
 * follow-up, the partial-dose text and the two-wrong-photos text. A dose that is merely late is
 * not yet a problem, and the previous build sent four messages where one was wanted. That is a
 * list of what was cut, not a cap on the list below: a message earns its place by being something
 * a caregiver can act on (user, 2026-12-05).
 *
 * Pure Kotlin, so the wording is tested rather than discovered in someone's inbox.
 */
object CaregiverMessages {

    /** Where the channel has a subject, which MMS does and a plain text does not. */
    fun subject(name: String): String = "DOSED: ${name.ifBlank { "your person" }}"

    internal fun who(name: String): String = name.ifBlank { "Your person" }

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

    /**
     * The missed dose, and the week behind it.
     *
     * One missed dose on its own cannot be acted on: somebody in another house cannot tell a bad
     * morning from a bad month, and that is the thing that decides whether they telephone (user,
     * 2026-12-05). The tally follows the alert rather than leading it, so the alert is still the
     * first thing read.
     */
    fun doseMissed(
        name: String,
        doseTime: String,
        week: WeekInReview.Tally? = null,
    ): String = buildString {
        append("${who(name)}: $doseTime dose missed.")
        WeekInReview.sentence(who(name), week)?.let {
            append(" ")
            append(it)
        }
    }

    fun stillAway(name: String, doseTime: String, hours: Int): String =
        "${who(name)}: $doseTime dose not taken, $hours hours, still out."

    /**
     * The person asked for help with a dose, and the photograph of what is in their hand goes
     * with it.
     *
     * Unlike the other messages, this one is the person's own doing rather than the app's
     * (user, 2026-12-05). It still leads with the name, because it is read on a lock screen
     * beside everything else, and it says which dose so that the answer can be specific.
     *
     * What the check said follows, because that is what the photograph is of. The correction
     * does not: "try again" is an instruction for the person at the camera, and sending it to
     * somebody in another house is telling them to do something they cannot do.
     */
    fun requestedAssistance(
        name: String,
        doseTime: String,
        problem: String? = null,
    ): String = buildString {
        append("${who(name)} has requested assistance with $doseTime dosage.")
        if (!problem.isNullOrBlank()) append(" $problem")
    }

    fun needsReordering(name: String, medicine: String, leftInBottle: Int): String =
        "${who(name)}: $medicine, $leftInBottle left in the bottle."
}
