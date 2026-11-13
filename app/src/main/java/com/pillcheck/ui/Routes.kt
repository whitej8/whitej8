package com.pillcheck.ui

/** Flat routes: the app is shallow on purpose, because the hot path is one tap. */
object Routes {
    const val SETUP = "setup"

    const val TODAY = "today"
    const val CAMERA = "camera"
    const val FILL = "fill"
    const val MEDS = "meds"
    const val ENROLL = "enroll"
    const val PRESCRIPTION = "prescription"
    const val ORGANIZER = "organizer"
    const val PLACES = "places"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    /** The query form is always used, so an empty value means "work out which dose". */
    fun camera(eventId: String?) = "$CAMERA?eventId=${eventId.orEmpty()}"

    fun enroll(medId: String) = "$ENROLL/$medId"
}
