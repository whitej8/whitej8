package com.pillcheck.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/** One APK, two roles picked at first launch. */
enum class Role { UNSET, PATIENT, WATCHER }

/**
 * Outcome of a dose. Only a pill photo produces [VERIFIED]; [OVERRIDE] and [UNVERIFIED] are
 * photo-backed too but alert the watcher phone because the check did not agree.
 */
enum class DoseStatus {
    /** Scheduled, not cleared yet. The reminder is sounding or snoozed. */
    PENDING,

    /** "Take at home" held the dose until she gets home (or the hard deadline). */
    WAITING_FOR_HOME,

    /** Photo matched the slot exactly. */
    VERIFIED,

    /** Photo did not match; logged anyway with a reason. Alerts both phones. */
    OVERRIDE,

    /** Check could not tell after retakes; logged anyway. Alerts the watcher phone. */
    UNVERIFIED,

    /** Doctor said skip. Logged deliberately, no alert. */
    HELD,

    /** Never cleared. Closed out at the next dose time or the hard deadline. */
    MISSED,

    /** As-needed med, logged outside any slot. No alert, no timer. */
    AS_NEEDED;

    val isCleared: Boolean
        get() = this == VERIFIED || this == OVERRIDE || this == UNVERIFIED ||
            this == HELD || this == AS_NEEDED

    /** Statuses the watcher phone is told about beyond the plain log line. */
    val alertsWatcher: Boolean
        get() = this == OVERRIDE || this == UNVERIFIED
}

/** Why she logged a dose the check did not agree with. */
enum class OverrideReason(val label: String) {
    DOSE_CHANGED("dose changed"),
    PILL_SPLIT("pill split"),
    RAN_OUT("ran out"),
    OTHER("other");

    companion object {
        fun fromName(name: String?): OverrideReason? = entries.firstOrNull { it.name == name }
    }
}

data class Medication(
    val id: String,
    val name: String,
    val strength: String,
    val color: String? = null,
    val shape: String? = null,
    val imprint: String? = null,
    val halfPillAllowed: Boolean = false,
    val active: Boolean = true,
    val referenceCount: Int = 0,
    /** Set when a lookalike check could not separate this med from another. */
    val lookalikeWith: List<String> = emptyList(),
) {
    val display: String get() = if (strength.isBlank()) name else "$name $strength"
}

data class DoseItem(val medId: String, val qty: Int)

/**
 * A dose time. She can add as many as she needs; each runs its own timeline and one photo
 * can only clear one slot.
 */
data class DoseSlot(
    val id: String,
    val label: String,
    val timeOfDay: LocalTime,
    val daysOfWeek: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val items: List<DoseItem> = emptyList(),
    val earlyWindowMinutes: Int = DEFAULTS_EARLY_WINDOW_MINUTES,
    /** Per-slot override of the household alert delay. */
    val alertDelayOverrideMinutes: Int? = null,
    val hardDeadlineMinutes: Int = DEFAULT_HARD_DEADLINE_MINUTES,
    val active: Boolean = true,
) {
    val pillCount: Int get() = items.sumOf { it.qty }

    companion object {
        const val DEFAULTS_EARLY_WINDOW_MINUTES = 60
        const val DEFAULT_HARD_DEADLINE_MINUTES = 4 * 60
    }
}

/** Per-pill outcome shown on the Result screen. Stays on her phone. */
data class PillMatchDetail(
    val medId: String?,
    val medName: String?,
    val expected: Int,
    val detected: Int,
    val verdict: Verdict,
) {
    enum class Verdict { MATCH, MISSING, EXTRA, UNKNOWN, COUNT_ONLY }

    val delta: Int get() = detected - expected
}

data class DoseEvent(
    val id: String,
    val slotId: String?,
    val scheduledAt: Instant?,
    val status: DoseStatus,
    val loggedAt: Instant? = null,
    val deviceTime: Instant? = null,
    val serverTime: Instant? = null,
    /** Next time the reminder sounds again. Null once cleared. */
    val nextAlarmAt: Instant? = null,
    val hardDeadlineAt: Instant? = null,
    val homeArrivalAt: Instant? = null,
    val reason: OverrideReason? = null,
    val reasonNote: String? = null,
    val matchDetail: List<PillMatchDetail> = emptyList(),
    /** Never synced. Auto-deleted after the retention window. */
    val photoUri: String? = null,
    val retakeCount: Int = 0,
    val synced: Boolean = false,
) {
    companion object {
        /** Deterministic so an early clear and the T alarm converge on one row. */
        fun idFor(slotId: String, scheduledAt: Instant): String =
            "$slotId@${scheduledAt.toEpochMilli()}"
    }
}

data class Household(
    val id: String,
    val patientUid: String,
    val watcherUid: String?,
    val pairedAt: Instant,
    val unpairedAt: Instant? = null,
) {
    val isPaired: Boolean get() = watcherUid != null && unpairedAt == null
}

/** Real home, or a trip home that expires on its own. Never leaves her phone. */
data class HomePlace(
    val id: String,
    val label: String,
    val wifiSsid: String?,
    /** Matched for real home; trip homes match the SSID only, because hotels run many APs. */
    val wifiBssid: String?,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Float = 150f,
    val bluetoothDeviceAddress: String? = null,
    val isTrip: Boolean = false,
    val expiresAt: Instant? = null,
) {
    fun isActive(now: Instant): Boolean = expiresAt == null || now.isBefore(expiresAt)

    /**
     * Real home pins the router by BSSID so a neighbour's identically named network does not
     * count. Trip homes cannot: a hotel serves one SSID from dozens of radios.
     */
    fun matchesWifi(ssid: String?, bssid: String?): Boolean {
        if (wifiBssid != null && !isTrip) return bssid != null && bssid.equals(wifiBssid, true)
        return wifiSsid != null && ssid != null && ssid.equals(wifiSsid, true)
    }
}

/** Household-wide settings. She owns them; they sync so both phones run the same timer. */
data class HouseholdSettings(
    val alertDelayMinutes: Int = DEFAULT_ALERT_DELAY_MINUTES,
    val shareMedNames: Boolean = false,
    val sharePhotos: Boolean = false,
    val photoRetentionDays: Int = 30,
    val appLockEnabled: Boolean = false,
    val fullScreenAlarm: Boolean = false,
    val heldDosePolicy: HeldDosePolicy = HeldDosePolicy.EMPTY_PALM_PHOTO,
    val secondOpinionEnabled: Boolean = true,
    val escalateSecondAlert: Boolean = true,
) {
    val alertDelay: Duration get() = Duration.ofMinutes(alertDelayMinutes.toLong())

    companion object {
        const val DEFAULT_ALERT_DELAY_MINUTES = 30
        const val MIN_ALERT_DELAY_MINUTES = 5
        const val MAX_ALERT_DELAY_MINUTES = 240
        const val ALERT_DELAY_STEP_MINUTES = 5

        /** 5..240 in 5 min steps, per spec. */
        fun clampAlertDelay(minutes: Int): Int {
            val stepped = (minutes / ALERT_DELAY_STEP_MINUTES) * ALERT_DELAY_STEP_MINUTES
            return stepped.coerceIn(MIN_ALERT_DELAY_MINUTES, MAX_ALERT_DELAY_MINUTES)
        }
    }
}

/** Answers the spec's open question about a dose the doctor said to skip. */
enum class HeldDosePolicy {
    /** She photographs an empty palm; it logs as HELD and no alert fires. */
    EMPTY_PALM_PHOTO,

    /** No photo; the slot closes as MISSED at the next dose time. */
    CLOSE_AS_MISSED,
}
