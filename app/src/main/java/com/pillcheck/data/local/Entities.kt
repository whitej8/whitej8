package com.pillcheck.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val strength: String,
    val type: String,
    /** Units left in the bottle; half pills take 0.5 per dose. Drives pharmacy refills. */
    val countOnHand: Double,
    val refillThresholdDays: Int,
    val missedHandling: String,
    val active: Boolean,
    /** Epoch day the refill pop-up was last shown, so it reappears once a day, not once. */
    val refillPromptedOn: Long?,
    val createdAt: Long,
    /** Who wrote the prescription, when the import read it. Shown, never acted on. */
    val prescriber: String = "",
    /** The directions verbatim. */
    val instructions: String = "",
    /** The imported line this medicine was read off. */
    val sourceLine: String = "",
    /** Epoch day the prescription was written. */
    val prescribedOn: Long? = null,
    val daySupply: Int? = null,
    val refills: Int? = null,
    /** Epoch day the prescription stops being valid; doses and reminders stop after it. */
    val endsOn: Long? = null,
)

/**
 * One enrollment photo's features. The photos themselves stay on their phone so match data can be
 * rebuilt after an app update; these rows are what the matcher actually reads.
 */
@Entity(
    tableName = "med_references",
    foreignKeys = [
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medId")],
)
data class MedReferenceEntity(
    @PrimaryKey val id: String,
    val medId: String,
    val photoUri: String,
    val embedding: ByteArray,
    val labHistogram: ByteArray,
    val aspectRatio: Float,
    val circularity: Float,
    val relativeSize: Float,
    val capturedAt: Long,
) {
    override fun equals(other: Any?): Boolean = other is MedReferenceEntity && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

/** A pair the matcher cannot separate. Doses containing it get a count check for those pills. */
@Entity(tableName = "lookalike_pairs", primaryKeys = ["medIdA", "medIdB"])
data class LookalikePairEntity(
    val medIdA: String,
    val medIdB: String,
    val distance: Float,
    val detectedAt: Long,
)

@Entity(tableName = "dose_slots")
data class DoseSlotEntity(
    @PrimaryKey val id: String,
    /** Minutes since local midnight: wall-clock, so the schedule follows local time. */
    val minuteOfDay: Int,
    /** Bitmask, MONDAY = bit 0 .. SUNDAY = bit 6. */
    val daysOfWeekMask: Int,
    val active: Boolean,
)

@Entity(
    tableName = "dose_slot_items",
    primaryKeys = ["slotId", "medId"],
    foreignKeys = [
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medId")],
)
data class DoseSlotItemEntity(
    val slotId: String,
    val medId: String,
    val count: Int,
)

/**
 * A closed dose. Rows exist only once a dose closes -- taken, partial or missed -- which is why
 * the log has no delay, retake or location columns to leak.
 */
@Entity(
    tableName = "dose_events",
    indices = [Index("slotId"), Index("scheduledAt")],
)
data class DoseEventEntity(
    @PrimaryKey val id: String,
    val slotId: String,
    val scheduledAt: Long,
    val status: String,
    val closedAt: Long,
)

/** One medicine within one dose: exactly one row of the doctor log. */
@Entity(
    tableName = "dose_lines",
    primaryKeys = ["eventId", "medId"],
    foreignKeys = [
        ForeignKey(
            entity = DoseEventEntity::class,
            parentColumns = ["id"],
            childColumns = ["eventId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medId")],
)
data class DoseLineEntity(
    val eventId: String,
    val medId: String,
    val prescribed: Int,
    val taken: Int,
    /** May be later than the dose time: a carried-over medicine is taken with the next dose. */
    val takenAt: Long?,
)

/**
 * A dose in flight. Deleted when the dose closes and never copied into the log, so delays,
 * retakes and whether they were away stay out of anything a doctor sees.
 */
@Entity(tableName = "alarm_state")
data class AlarmStateEntity(
    @PrimaryKey val eventId: String,
    val slotId: String,
    val scheduledAt: Long,
    val delays: Int,
    val nextAlarmAt: Long?,
    val waitingForHome: Boolean,
    val homeArrivalAt: Long?,
    val wrongPhotoCount: Int,
    val lateTextSent: Boolean,
    val missedCutoffAt: Long,
)

/** The learned whole-dose signature. Features only: no photo ever reaches this table. */
@Entity(tableName = "dose_signatures")
data class DoseSignatureEntity(
    @PrimaryKey val slotId: String,
    val mean: ByteArray,
    val m2: ByteArray,
    val sampleCount: Int,
    val updatedAt: Long,
) {
    override fun equals(other: Any?): Boolean =
        other is DoseSignatureEntity && other.slotId == slotId &&
            other.sampleCount == sampleCount

    override fun hashCode(): Int = slotId.hashCode() * 31 + sampleCount
}

/** Home and travel homes. Never leave their phone, never exported. */
@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey val id: String,
    val label: String,
    val wifiSsid: String?,
    val wifiBssid: String?,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Float,
    val bluetoothDeviceAddress: String?,
    val isTravel: Boolean,
    /** Epoch day they return home or move on. */
    val endDate: Long?,
    val endKind: String?,
    val createdAt: Long,
)

/** Single row, id 1. */
@Entity(tableName = "organizer")
data class OrganizerEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean,
    val days: Int,
    /** Epoch day. */
    val refillDate: Long?,
    val reminderLeadMinutes: Int,
    val earlyNoticeDays: Int,
    /** Epoch day of the last verified day. */
    val verifiedThrough: Long?,
    val lastVerifiedAt: Long?,
    /** Epoch day the fill reminder was last shown. */
    val remindedOn: Long?,
)

@Entity(tableName = "organizer_compartments", primaryKeys = ["dayIndex", "orderIndex"])
data class OrganizerCompartmentEntity(
    val dayIndex: Int,
    /** Position within the day, in dose order. */
    val orderIndex: Int,
    val slotId: String,
    /** Set when a prescription change means this compartment has to be re-checked. */
    val needsRecheck: Boolean,
)

@Entity(tableName = "sms_recipients")
data class SmsRecipientEntity(
    @PrimaryKey val id: String,
    val number: String,
    val label: String,
    /** Comma-separated [com.pillcheck.domain.AlertType] names this recipient does NOT get. */
    val disabledAlerts: String,
)

/** A text waiting to go out, so a failed send retries instead of vanishing. */
@Entity(tableName = "outbound_texts", indices = [Index("sentAt")])
data class OutboundTextEntity(
    @PrimaryKey val id: String,
    val number: String,
    val body: String,
    val alert: String,
    val queuedAt: Long,
    val attempts: Int,
    val sentAt: Long?,
    val lastError: String?,
)

/** "Are you traveling?" was asked here; don't ask again for a week if they said no. */
@Entity(tableName = "travel_prompts")
data class TravelPromptEntity(
    @PrimaryKey val locationKey: String,
    val promptedAt: Long,
    val declinedUntil: Long?,
)
