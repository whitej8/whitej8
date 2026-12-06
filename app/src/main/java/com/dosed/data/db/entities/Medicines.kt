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
    /**
     * Whether the walkthrough still wants the other side of this one.
     *
     * One photograph is the rule: a pill lands whichever way up it falls, and a plain face looks
     * the same both ways, so a second one would be a tap for nothing. This is set when the first
     * photograph says otherwise, either because the face is marked or because another medicine
     * in the same dose looks like it (see FaceCheck, user 2026-12-03).
     */
    val needsBackFace: Boolean = false,

    // The prescription detail, kept rather than parsed and discarded (SPEC.md section 7).
    val prescriber: String? = null,
    val directions: String? = null,
    val writtenDateEpochDay: Long? = null,
    val daySupply: Int? = null,
    val refills: Int? = null,
    /**
     * Only a stated expiry may stop a reminder: not supply arithmetic, and not a refill-by date
     * (SPEC.md section 8).
     */
    val validUntilEpochDay: Long? = null,
    /**
     * The number of days the directions say to take it for, when they say so: "for 10 days".
     * Null for everything that does not end, which is most of them.
     */
    val courseDays: Int? = null,
    /** Day one of that course: the day its first dose was actually taken, not the written date. */
    val courseStartedEpochDay: Long? = null,
    /**
     * The day the refills lapse. It ends nothing and stops nothing; it exists so the app can
     * say in advance that a repeat has to be collected.
     */
    val refillsByEpochDay: Long? = null,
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
 * One reference photograph: one face of one shape of one medicine.
 *
 * **A medicine can have more than one shape.** Supplements in particular are sold as a mixture of
 * tablets and softgels in the same tub, and a pill that fails the check because it is the other
 * shape in the same bottle is a false failure every single day (user, 2026-12-04). The
 * walkthrough asks for shape 0 only; further shapes are added from the medicine itself.
 *
 * Retaking replaces, per shape and per face: a refill that looks different makes the old photo
 * wrong rather than extra.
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
    indices = [
        Index("medicationId"),
        Index(value = ["medicationId", "shape", "face"], unique = true),
    ],
)
data class MedReferenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long,
    val face: ReferenceFace,
    val path: String,
    val capturedAtUtcMillis: Long,
    /**
     * Which shape of this medicine. 0 for the only shape, which is almost every medicine.
     *
     * The walkthrough never asks for anything but 0, so nothing about the ordinary case changes;
     * the numbers above it come from photographing another shape on the medicine's own screen.
     */
    val shape: Int = 0,
    /**
     * The pill across its narrow axis, in millimetres, measured against a card of known size.
     *
     * Null when it was photographed without one, which means the size of this medicine is
     * unknown and no size check can be made against it. That is reported rather than assumed: a
     * 10 mg and a 20 mg of the same drug can be the same colour and the same shape and differ
     * only here, and taking the wrong one is not a cosmetic failure (user, 2026-12-04).
     */
    val widthMm: Double? = null,
    /** The pill along its long axis, in millimetres. Null for the same reason as [widthMm]. */
    val lengthMm: Double? = null,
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
