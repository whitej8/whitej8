package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dosed.domain.MedicationForm
import com.dosed.domain.ReferenceFace

/**
 * A medicine, and the prescription it came from kept verbatim.
 *
 * The import is a copy of the prescription and there is usually no bottle in the room, so the
 * imported line is what a row is checked against (SPEC.md section 7). It is never edited.
 */
@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val strength: String,
    val form: MedicationForm = MedicationForm.UNKNOWN,
    val active: Boolean = true,

    /**
     * Whether the check expects to see this medicine in the photo. Defaults to true, including
     * for an unknown form: asking for the photo is the safer error, and it is one drag to change
     * (SPEC.md sections 5 and 8). Only this group forms the expectation the check runs against.
     */
    val requiresImage: Boolean = true,

    // The prescription detail, kept rather than parsed and discarded (SPEC.md section 7).
    val prescriber: String? = null,
    val directions: String? = null,
    val writtenDateEpochDay: Long? = null,
    val daySupply: Int? = null,
    val refills: Int? = null,
    /**
     * Only a stated expiry or refills-lapse date may stop a reminder. Supply arithmetic may not
     * (SPEC.md section 8).
     */
    val validUntilEpochDay: Long? = null,
    /** The imported line, character for character. The one thing the review screen cannot edit. */
    val sourceLine: String? = null,

    // Stock, in units. Two numbers because a bottle and a pill box are different places, and a
    // reorder is judged against bottle stock, which is total less box (SPEC.md section 12).
    val totalOnHand: Int? = null,
    val inOrganizer: Int = 0,
    /** Overrides the global reorder threshold, because pack sizes differ. */
    val reorderAtOverride: Int? = null,
)

/**
 * One reference photograph. Both faces of every medicine that is in a dose, which is what makes a
 * face-down pill matchable at dose time (SPEC.md section 9).
 *
 * Retaking replaces: a refill that looks different makes the old photos wrong rather than extra.
 */
@Entity(
    tableName = "med_references",
    foreignKeys = [
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medicationId"), Index(value = ["medicationId", "face"], unique = true)],
)
data class MedReferenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long,
    val face: ReferenceFace,
    val path: String,
    val capturedAtUtcMillis: Long,
)

/**
 * Two medicines whose references are closer to each other than the lookalike threshold. They are
 * checked by combined count, and the warning is stated once on the medicine, never at dose time
 * (SPEC.md section 5).
 */
@Entity(
    tableName = "lookalike_pairs",
    foreignKeys = [
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationIdA"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationIdB"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("medicationIdA"),
        Index("medicationIdB"),
        Index(value = ["medicationIdA", "medicationIdB"], unique = true),
    ],
)
data class LookalikePairEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationIdA: Long,
    val medicationIdB: Long,
    /** The distance measured between their references, for the note on the medicine. */
    val distance: Double,
)
