package com.pillcheck.sms

import com.pillcheck.domain.AlertType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The exact wording of every text. Pure string building, so what the people on the SMS list
 * actually read is unit-testable.
 *
 * Texts carry dose times, status and medicine names. They never carry a photo, a location, a
 * delay count or a retake count -- none of which the relay even has, because there is no relay.
 */
object AlertComposer {

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

    data class Alert(val type: AlertType, val body: String)

    fun time(instant: Instant, zone: ZoneId): String = TIME.format(instant.atZone(zone))

    /** "9:00 AM dose not taken, 30 min late" */
    fun doseLate(scheduledAt: Instant, late: Duration, zone: ZoneId) = Alert(
        AlertType.DOSE_LATE,
        "${time(scheduledAt, zone)} dose not taken, ${late.toMinutes()} min late",
    )

    /** "9:00 AM dose missed" */
    fun doseMissed(scheduledAt: Instant, zone: ZoneId) = Alert(
        AlertType.DOSE_MISSED,
        "${time(scheduledAt, zone)} dose missed",
    )

    /** "9:00 AM dose taken late, 9:47 AM" */
    fun takenLate(scheduledAt: Instant, takenAt: Instant, zone: ZoneId) = Alert(
        AlertType.TAKEN_LATE,
        "${time(scheduledAt, zone)} dose taken late, ${time(takenAt, zone)}",
    )

    /** "9:00 AM partial dose: Med B not taken" */
    fun partialDose(scheduledAt: Instant, notTaken: String, zone: ZoneId) = Alert(
        AlertType.PARTIAL_DOSE,
        "${time(scheduledAt, zone)} partial dose: $notTaken not taken",
    )

    /** "9:00 AM: wrong pills photographed twice (expected Med A, saw Med D)" */
    fun wrongTwice(
        scheduledAt: Instant,
        expected: List<String>,
        saw: List<String>,
        zone: ZoneId,
    ) = Alert(
        AlertType.WRONG_TWICE,
        buildString {
            append("${time(scheduledAt, zone)}: wrong pills photographed twice (")
            append("expected ${expected.joinToString(", ").ifBlank { "this dose" }}")
            append(", saw ${saw.joinToString(", ").ifBlank { "something else" }})")
        },
    )

    /** "Med A pharmacy refill needed: 6 days left" */
    fun pharmacyRefill(medicine: String, daysLeft: Int) = Alert(
        AlertType.PHARMACY_REFILL,
        "$medicine pharmacy refill needed: $daysLeft days left",
    )

    /** "Pill Check was reset on her phone" */
    fun appReset() = Alert(
        AlertType.APP_RESET,
        "Pill Check was reset on her phone",
    )
}
