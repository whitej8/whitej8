package com.dosed.ui

/**
 * Where the app can go.
 *
 * Today is the only entry point, and everything else hangs off its menu: a menu of destinations,
 * not a menu of choices, which is why it does not break the no-choices principle (SPEC.md
 * section 7).
 *
 * Setup is deliberately **one** destination rather than a flow of them. The previous build sent
 * the user out to another screen and expected them back, and that round trip is what made
 * rotation restart the wizard (SPEC.md section 14), so the wizard's steps are state inside one
 * destination and never routes of their own.
 */
object Destinations {

    const val TODAY = "today"
    const val MENU = "menu"
    const val MEDICATIONS = "medications"
    const val PRESCRIPTIONS = "prescriptions"
    const val PILL_BOX = "pillBox"
    const val MEDICINE_NEW = "medicine/0"
    const val SETUP = "setup"
    const val IMPORT = "import"
    const val DOSE_TIMES = "doseTimes"
    const val REFERENCE_PHOTOS = "referencePhotos"
    const val ORGANIZER = "organizer"
    const val HISTORY = "history"
    const val EXPORT = "export"
    const val HOME = "home"
    const val SETTINGS = "settings"

    /** One medicine, opened as something to read rather than a form (SPEC.md section 7). */
    const val MEDICINE = "medicine/{medicationId}"

    fun medicine(medicationId: Long): String = "medicine/$medicationId"

    /**
     * The camera and the check, for one live dose. Keyed by the dose event rather than the dose
     * time, because the same dose time happens again tomorrow.
     */
    const val DOSE = "dose/{eventId}"

    fun dose(eventId: Long): String = "dose/$eventId"

    const val ARG_MEDICATION_ID = "medicationId"
    const val ARG_EVENT_ID = "eventId"
}
