package com.pillcheck.ui

/** Flat routes: the app is shallow on purpose, because the hot path is one tap. */
object Routes {
    const val SETUP = "setup"

    const val TODAY = "today"
    const val CAMERA = "camera"
    const val FILL = "fill"
    const val MEDS = "meds"
    const val IMPORT = "import"
    const val BOTTLE = "bottle"
    const val ENROLL = "enroll"
    const val PRESCRIPTION = "prescription"
    const val ORGANIZER = "organizer"
    const val PLACES = "places"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    /** The query form is always used, so an empty value means "work out which dose". */
    fun camera(eventId: String?) = "$CAMERA?eventId=${eventId.orEmpty()}"

    /**
     * The medicine list, optionally opened straight onto one medicine.
     *
     * The menu links to a named medicine rather than to the list, so editing one is a single
     * tap from anywhere instead of a list to read and a row to find in it.
     */
    fun meds(medId: String? = null) = "$MEDS?medId=${medId.orEmpty()}"

    fun enroll(medId: String) = "$ENROLL/$medId"
}
