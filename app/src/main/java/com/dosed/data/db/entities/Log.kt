package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dosed.domain.DoseStatus

/**
 * One occurrence of one dose time: the log.
 *
 * A row opens when the dose does and closes with a status. Nothing about how it was fought with
 * is here: delays and retakes live in [AlarmStateEntity], which is deleted at close and never
 * copied into the log, which is why there is no column for either (SPEC.md section 15).
 */
@Entity(
    tableName = "dose_events",
    foreignKeys = [
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("slotId"),
        Index(value = ["slotId", "scheduledUtcMillis"], unique = true),
        Index("scheduledUtcMillis"),
    ],
)
data class DoseEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slotId: Long,
    val scheduledUtcMillis: Long,
    val closedUtcMillis: Long? = null,
    val status: DoseStatus = DoseStatus.OPEN,

    /** Taken anyway. Set with the verdict and the photo below (SPEC.md section 4). */
    val clearedByHand: Boolean = false,
    /**
     * What the check said at the time, in its own words, because that is what goes to the
     * caregiver verbatim and what History shows on an override.
     */
    val checkVerdict: String? = null,
    /**
     * The override photo. The photo store has exactly one write path and it is reachable only
     * from the override; a dose that passes writes nothing (SPEC.md section 4). Deleted at the
     * configured retention (section 12).
     */
    val photoPath: String? = null,
)

/**
 * Per-medicine detail for one event: what was expected, and what was matched.
 *
 * Matches are counted, because matching is the reliable operation. The pile is not counted
 * (SPEC.md section 5).
 */
@Entity(
    tableName = "dose_lines",
    foreignKeys = [
        ForeignKey(
            entity = DoseEventEntity::class,
            parentColumns = ["id"],
            childColumns = ["eventId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("eventId"),
        Index("medicationId"),
        Index(value = ["eventId", "medicationId"], unique = true),
    ],
)
data class DoseLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val medicationId: Long,
    /** The name as it read at the time, so an old log survives a medicine being renamed. */
    val medicationName: String,
    val expectedCount: Int,
    val matchedCount: Int = 0,
    /** False for a medicine in the no-image group: it can never make a check fail. */
    val requiresImage: Boolean = true,
)

/**
 * The live state of a dose in flight.
 *
 * **Deleted when the dose closes.** None of it is history: a delay count or a retake count in the
 * log would be a column a doctor's export could quietly grow (SPEC.md sections 12 and 15).
 */
@Entity(
    tableName = "alarm_state",
    foreignKeys = [
        ForeignKey(
            entity = DoseEventEntity::class,
            parentColumns = ["id"],
            childColumns = ["eventId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["eventId"], unique = true)],
)
data class AlarmStateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val delays: Int = 0,
    val retakes: Int = 0,
    /** Held by Take at home. It sounds again every held-dose re-alarm while still away. */
    val waitingForHome: Boolean = false,
    val nextAlarmUtcMillis: Long? = null,
    /**
     * When this dose closes as Missed. Measured back from the next dose, not forward from this
     * one, which is what lets the window fit the schedule (SPEC.md section 3).
     */
    val missedCutoffUtcMillis: Long,
    /** The last failure the check reported, and how many times running. Section 5. */
    val lastFailure: String? = null,
    val sameFailureCount: Int = 0,
    val awayAlertSentUtcMillis: Long? = null,
)

/**
 * What one dose time's handful normally looks like: a running mean and variance, so no past photo
 * and no past feature vector is retained.
 *
 * It is deliberately demoted. It may lower a complaint and may never raise one or fill an
 * expectation, because it cannot name anything and naming is what the user needs (SPEC.md
 * section 5). A changed dose resets it: the learned handful described the old prescription.
 */
@Entity(
    tableName = "dose_signatures",
    foreignKeys = [
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["slotId"], unique = true)],
)
data class DoseSignatureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slotId: Long,
    /** How many passing doses are folded in. Zero means there is nothing to compare against. */
    val samples: Int = 0,
    /** Order-invariant descriptor, as mean and variance per term, serialised as CSV of doubles. */
    val meanCsv: String = "",
    val varianceCsv: String = "",
    val updatedUtcMillis: Long = 0,
)
