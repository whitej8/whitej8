package com.dosed.domain

/**
 * Whether a dose time is set up well enough to be reminded about, and what to do if it is not.
 *
 * **Nothing sounds, opens, closes or is reported for a dose that was never finished being set
 * up** (user, 2026-12-09). The app was marking doses missed and reporting them on a phone whose
 * setup had never been completed, because the only gate on any of it was a flag called
 * `setupSeen`, and that flag is set when the wizard is *left*, not when it is finished. Backing
 * out of setup once was enough to start the alarms for dose times that had no medicines in them
 * and no reference photographs to check against.
 *
 * So readiness is no longer a thing the person was asked and is now a thing about the data: a
 * dose time with medicines in it, every one of which the camera can actually check. That cannot
 * be satisfied by dismissing a screen.
 */
object DoseReadiness {

    /**
     * @param medicines how many medicines are in this dose time.
     * @param unphotographed how many of those still owe the camera a reference.
     */
    fun ready(medicines: Int, unphotographed: Int): Boolean =
        medicines > 0 && unphotographed == 0

    /** What to do with a dose that is already open. */
    enum class Closing {
        /** Still live, still inside its window. */
        LEAVE_OPEN,

        /**
         * Throw it away without a word.
         *
         * A dose time that is not set up cannot be cleared: the check has nothing to compare
         * against, so the alarm would sound with no right answer and the cutoff would then
         * record a miss that never happened. Recording that miss is worse than losing the row,
         * because it is a false entry in a medical log and it feeds the tally in the next
         * message to a caregiver.
         */
        DISCARD,

        /** Past its cutoff, and it was a real dose. Closed as missed, caregiver told. */
        MISS,
    }

    fun closing(slotReady: Boolean, pastCutoff: Boolean): Closing = when {
        !slotReady -> Closing.DISCARD
        pastCutoff -> Closing.MISS
        else -> Closing.LEAVE_OPEN
    }
}
