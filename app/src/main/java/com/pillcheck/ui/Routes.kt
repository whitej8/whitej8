package com.pillcheck.ui

/** Flat routes: this app is shallow on purpose. */
object Routes {
    const val ROLE = "role"
    const val PAIR_PATIENT = "pair/patient"
    const val PAIR_WATCHER = "pair/watcher"
    const val PERMISSIONS = "permissions"

    const val TODAY = "today"
    const val CAPTURE = "capture"
    const val MEDS = "meds"
    const val ENROLL = "enroll"
    const val SCHEDULE = "schedule"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val HOME_SETUP = "home-setup"

    const val WATCHER_TODAY = "watcher/today"
    const val WATCHER_HISTORY = "watcher/history"
    const val WATCHER_SETTINGS = "watcher/settings"

    /** The query form is always used, so an empty value means "work out which dose". */
    fun capture(eventId: String?) = "$CAPTURE?eventId=${eventId.orEmpty()}"
    fun enroll(medId: String) = "$ENROLL/$medId"
}
