package com.pillcheck.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How a medicine shows up at dose time. Decides how it is enrolled and counted. */
enum class MedicineType(val label: String, val countable: Boolean) {
    PILL("Pill", true),
    HALF_PILL("Half pill", true),
    LIQUID("Liquid", false),
    INHALER("Inhaler", false),
    OTHER("Other", false);

    /** Half a tablet takes half a unit off the count on hand. */
    val unitsPerDose: Double get() = if (this == HALF_PILL) 0.5 else 1.0

    /**
     * How many images this form needs.
     *
     * A tablet gets two because its two faces can look nothing alike, and the imprint is
     * usually on one of them. An inhaler or a bottle looks the same from any useful angle, so
     * asking twice would be asking for nothing.
     */
    val imagesWanted: Int get() = if (this == PILL || this == HALF_PILL) 2 else 1

    /**
     * What to do for image [index], counted from zero.
     *
     * Dark surface rather than "a surface that isn't the same colour": most medicines are pale,
     * and one instruction someone can follow beats a rule they have to apply.
     */
    fun captureHint(index: Int): String = when (this) {
        PILL -> if (index == 0) "Place 1 tablet on a dark surface." else "Now turn it over."
        HALF_PILL ->
            if (index == 0) "Place half a tablet on a dark surface." else "Now turn it over."

        LIQUID -> "Stand the bottle on a dark surface, label facing you."
        INHALER -> "Lay the inhaler on a dark surface."
        OTHER -> "Place it on a dark surface."
    }
}

/** What happens to a medicine when its dose is missed. Follow the label or the pharmacist. */
enum class MissedHandling(val label: String) {
    SKIP("Skip it"),
    ADD_TO_NEXT("Add to next dose"),
}

/** The only three things the doctor log records. */
enum class DoseStatus(val label: String) {
    TAKEN("Taken"),
    PARTIAL("Partial"),
    MISSED("Missed"),
}

enum class AlertType(val label: String) {
    DOSE_LATE("Dose late"),
    DOSE_MISSED("Dose missed"),
    WRONG_TWICE("Wrong medicines twice"),
    PARTIAL_DOSE("Partial dose logged"),
    TAKEN_LATE("Taken after the late text"),
    PHARMACY_REFILL("Pharmacy refill due"),
    APP_RESET("App reset or reinstalled");

    companion object {
        fun fromName(name: String?): AlertType? = entries.firstOrNull { it.name == name }
        val all: Set<AlertType> get() = entries.toSet()
    }
}

data class Medication(
    val id: String,
    val name: String,
    val strength: String,
    val type: MedicineType = MedicineType.PILL,
    /** Units left in the bottle. Half pills count 0.5 per dose. */
    val countOnHand: Double = 0.0,
    /** Pharmacy refill reminder fires with this many days of supply left. */
    val refillThresholdDays: Int = DEFAULT_REFILL_THRESHOLD_DAYS,
    val missedHandling: MissedHandling = MissedHandling.SKIP,
    val active: Boolean = true,
    val referenceCount: Int = 0,
    /** Medicines the lookalike check could not separate from this one. */
    val lookalikeWith: List<String> = emptyList(),
    /**
     * The prescription this medicine came in on, kept so it can be read back whole.
     *
     * An imported medicine arrives as four words on a list, and four words are not enough to
     * check it against the bottle or to answer "why am I taking this". The document said more
     * than that, so none of it is thrown away.
     */
    val prescriber: String = "",
    /** The directions verbatim: "Take 1 tablet by mouth twice daily." */
    val instructions: String = "",
    /** The line the import read it off, so it can be compared with the label character by character. */
    val sourceLine: String = "",
    val prescribedOn: LocalDate? = null,
    val daySupply: Int? = null,
    val refills: Int? = null,
    /**
     * The day this prescription stops being valid, when the document stated one.
     *
     * Past this date the medicine stops being put into doses and stops being reminded about,
     * because a finished course is not a dose anyone should be chased for. Only a stated date
     * ever lands here -- see [PrescriptionParser.ParsedMedicine.endsOn] for why a computed one
     * is not allowed to do this.
     */
    val endsOn: LocalDate? = null,
) {
    val display: String get() = if (strength.isBlank()) name else "$name $strength"

    /** Enrollment is required before a medicine can appear in a dose. */
    val enrolled: Boolean get() = referenceCount >= type.imagesWanted

    /** The course ran out: it stays in the list, visibly finished, and stops being reminded. */
    fun lapsedOn(today: LocalDate): Boolean = endsOn?.let { today.isAfter(it) } == true

    /** Whether this medicine still belongs in a dose on [today]. */
    fun activeOn(today: LocalDate): Boolean = active && !lapsedOn(today)

    /** Whether the import captured anything beyond a name and a strength. */
    val hasPrescriptionDetail: Boolean
        get() = prescriber.isNotBlank() || instructions.isNotBlank() ||
            sourceLine.isNotBlank() || prescribedOn != null || daySupply != null ||
            refills != null || endsOn != null

    companion object {
        const val DEFAULT_REFILL_THRESHOLD_DAYS = 7
        const val MIN_REFERENCE_PHOTOS = 1
        const val TARGET_REFERENCE_PHOTOS = 1
    }
}

data class DoseItem(val medId: String, val count: Int)

/** A dose time. They add as many as they need. */
data class DoseSlot(
    val id: String,
    val timeOfDay: LocalTime,
    val daysOfWeek: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val items: List<DoseItem> = emptyList(),
    val active: Boolean = true,
) {
    val pillCount: Int get() = items.sumOf { it.count }

    /** "9:00 AM dose" -- what the camera screen and every text call it. */
    val name: String get() = "${TIME_FORMAT.format(timeOfDay)} dose"

    companion object {
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
    }
}

/** One medicine within one dose. This is a row of the doctor log. */
data class DoseLine(
    val medId: String,
    val prescribed: Int,
    val taken: Int,
    /** Set when this medicine was actually taken, which may be at a later dose. */
    val takenAt: Instant? = null,
) {
    val complete: Boolean get() = taken >= prescribed
    val outstanding: Int get() = (prescribed - taken).coerceAtLeast(0)
}

/**
 * A closed dose. Rows exist only once a dose closes -- matched, logged partial, or missed. An
 * open dose lives in [AlarmState] instead, which is deliberately not part of the log.
 */
data class DoseEvent(
    val id: String,
    val slotId: String,
    val scheduledAt: Instant,
    val lines: List<DoseLine>,
    val closedAt: Instant,
) {
    val status: DoseStatus
        get() = when {
            lines.isEmpty() -> DoseStatus.MISSED
            lines.all { it.complete } -> DoseStatus.TAKEN
            lines.any { it.taken > 0 } -> DoseStatus.PARTIAL
            else -> DoseStatus.MISSED
        }

    /** First time anything in this dose was taken; drives the "taken late" text. */
    val firstTakenAt: Instant? get() = lines.mapNotNull { it.takenAt }.minOrNull()

    companion object {
        /** Deterministic, so the alarm and an early capture converge on one dose. */
        fun idFor(slotId: String, scheduledAt: Instant): String =
            "$slotId@${scheduledAt.toEpochMilli()}"
    }
}

/**
 * Everything about a dose that is in flight: how many times they delayed, whether it is held for
 * arrival at home, how many wrong-medicine photos they have taken, which texts already went out.
 *
 * Deleted when the dose closes. None of it reaches the doctor log, which is why the log has no
 * delay or location columns.
 */
data class AlarmState(
    val eventId: String,
    val slotId: String,
    val scheduledAt: Instant,
    val delays: Int = 0,
    val nextAlarmAt: Instant? = null,
    val waitingForHome: Boolean = false,
    val homeArrivalAt: Instant? = null,
    val wrongPhotoCount: Int = 0,
    val lateTextSent: Boolean = false,
    val missedCutoffAt: Instant,
)

data class SmsRecipient(
    val id: String,
    val number: String,
    val label: String = "",
    val enabledAlerts: Set<AlertType> = AlertType.all,
) {
    fun wants(alert: AlertType): Boolean = alert in enabledAlerts
}

data class AppSettings(
    val alertDelayMinutes: Int = DEFAULT_ALERT_DELAY_MINUTES,
    /** A dose is missed when the next one is closer than this fraction of the gap. */
    val missedCutoffFraction: Float = DEFAULT_CUTOFF_FRACTION,
    val earlyWindowCapMinutes: Int = DEFAULT_EARLY_WINDOW_CAP_MINUTES,
    /**
     * When the first dose of a day lands when a schedule is proposed, as minutes past
     * midnight. The rest of the day is divided evenly from here, so moving it moves every
     * proposed time with it.
     */
    val firstDoseMinuteOfDay: Int = DEFAULT_FIRST_DOSE_MINUTE,
    /** Minutes before the first dose of the day that the refill pop-ups appear. */
    val refillReminderLeadMinutes: Int = 60,
    val travelDistanceMiles: Int = DEFAULT_TRAVEL_DISTANCE_MILES,
    val appLockEnabled: Boolean = false,
    val fullScreenAlarm: Boolean = false,
    val updateManifestUrl: String = "",
    /** The chosen alarm sound, or blank for the phone's own alarm sound. */
    val alarmSoundUri: String = "",
    /**
     * Bumped every time the alarm sound changes.
     *
     * A notification channel's sound cannot be edited after the channel exists, and recreating
     * one under the same id restores the old settings rather than the new ones. A new id is the
     * only way the phone actually plays a different sound, so the id carries this number.
     */
    val alarmChannelSerial: Int = 0,
) {
    val alertDelay: Duration get() = Duration.ofMinutes(alertDelayMinutes.toLong())

    val firstDoseTime: java.time.LocalTime
        get() = java.time.LocalTime.ofSecondOfDay(firstDoseMinuteOfDay.toLong() * 60)

    companion object {
        const val DEFAULT_ALERT_DELAY_MINUTES = 30

        /** 9 AM. Early enough to be before the day starts, late enough not to be an alarm. */
        const val DEFAULT_FIRST_DOSE_MINUTE = 9 * 60

        /**
         * 15 minutes, not 5. `setExactAndAllowWhileIdle` is throttled in Doze to roughly one
         * firing per app per 9 minutes, so a shorter repeat would be a number the app cannot
         * honour.
         */
        const val MIN_ALERT_DELAY_MINUTES = 15
        const val MAX_ALERT_DELAY_MINUTES = 240
        const val ALERT_DELAY_STEP_MINUTES = 5

        const val DEFAULT_CUTOFF_FRACTION = 0.25f
        const val DEFAULT_EARLY_WINDOW_CAP_MINUTES = 60
        const val DEFAULT_TRAVEL_DISTANCE_MILES = 300

        fun clampAlertDelay(minutes: Int): Int {
            val stepped = (minutes / ALERT_DELAY_STEP_MINUTES) * ALERT_DELAY_STEP_MINUTES
            return stepped.coerceIn(MIN_ALERT_DELAY_MINUTES, MAX_ALERT_DELAY_MINUTES)
        }
    }
}

/** Home, or wherever they are staying on a trip. Never leaves their phone. */
data class Place(
    val id: String,
    val label: String,
    val wifiSsid: String?,
    /**
     * Real home pins the router, so a neighbour's identically named network does not count.
     * Travel homes cannot: a hotel serves one name from dozens of access points.
     */
    val wifiBssid: String?,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Float = 150f,
    val bluetoothDeviceAddress: String? = null,
    val isTravel: Boolean = false,
    /** Travel mode only: the day they return home, or move to the next location. */
    val endDate: LocalDate? = null,
    val endKind: TravelEnd? = null,
) {
    fun isActive(today: LocalDate): Boolean = endDate == null || !today.isAfter(endDate)

    fun matchesWifi(ssid: String?, bssid: String?): Boolean {
        if (wifiBssid != null && !isTravel) return bssid != null && bssid.equals(wifiBssid, true)
        return wifiSsid != null && ssid != null && ssid.equals(wifiSsid, true)
    }

    companion object {
        const val HOME_ID = "home"
    }
}

enum class TravelEnd { RETURN_HOME, NEXT_LOCATION }

/** The pill organizer layout: which compartment belongs to which dose time. */
data class Organizer(
    val days: Int = DEFAULT_DAYS,
    /** One entry per compartment, in fill order: day index 0-based, then the dose it holds. */
    val compartments: List<Compartment> = emptyList(),
    /** The day they refill. Defaults to the day after the last filled day. */
    val refillDate: LocalDate? = null,
    val reminderLeadMinutes: Int = 60,
    /** 0 to 7 days of advance notice. Default 0: no early notification. */
    val earlyNoticeDays: Int = 0,
    /** The last day whose compartments have been verified. */
    val verifiedThrough: LocalDate? = null,
    val lastVerifiedAt: Instant? = null,
    val enabled: Boolean = false,
) {
    data class Compartment(val dayIndex: Int, val slotId: String)

    val slotsPerDay: Int get() = compartments.map { it.dayIndex }.distinct().size.let {
        if (it == 0) 0 else compartments.size / it
    }

    fun compartmentsFor(dayIndex: Int): List<Compartment> =
        compartments.filter { it.dayIndex == dayIndex }

    /** Compartments they still have to fill, as the fill camera walks them. */
    fun dayDates(start: LocalDate): List<LocalDate> = (0 until days).map { start.plusDays(it.toLong()) }

    companion object {
        const val DEFAULT_DAYS = 7
        const val MAX_EARLY_NOTICE_DAYS = 7
    }
}

/** A text waiting to go out. Queued so a failed send retries instead of vanishing. */
data class OutboundText(
    val id: String,
    val number: String,
    val body: String,
    val alert: AlertType,
    val queuedAt: Instant,
    val attempts: Int = 0,
    val sentAt: Instant? = null,
)

internal fun ZoneId.today(): LocalDate = LocalDate.now(this)
