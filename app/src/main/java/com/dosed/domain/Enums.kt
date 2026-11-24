package com.dosed.domain

/**
 * The vocabulary the rest of the app agrees on. Pure Kotlin with no Android imports, because
 * SPEC.md section 19 keeps the logic that has to be right in the one layer that can be verified
 * without a phone.
 */

/** How a dose ended. SPEC.md sections 3, 4 and 12. */
enum class DoseStatus {
    /** Live: opened by its alarm or its early window, not yet dealt with. */
    OPEN,

    /** The check passed, or the dose had nothing to photograph. Nothing is sent. */
    TAKEN,

    /** Taken anyway. The photo and what the check said go to the caregiver. */
    CLEARED_BY_HAND,

    /** The cutoff closed it. The caregiver is told. */
    MISSED,

    /**
     * A missed dose that was actually taken, corrected from History. A log correction, not a
     * reopening: nothing is sent, because the missed message has already gone.
     */
    RECORDED_LATE,
    ;

    val isClosed: Boolean get() = this != OPEN
}

/**
 * The dosage form. It is a **hint** for whether the check expects an image of this medicine and
 * for the wording of its reference-photo step, and nothing more: which medicines are checked is
 * the user's decision, per medicine (SPEC.md section 5).
 */
enum class MedicationForm {
    TABLET,

    /**
     * Half a tablet, which real directions do say ("take half a tablet daily"). It is its own form
     * rather than a count of 0.5: it changes what the reference photo is of, and it takes half a
     * unit off the stock at a dose.
     */
    HALF_TABLET,
    CAPSULE,
    LIQUID,
    INHALER,
    INJECTION,
    PATCH,
    CREAM,
    DROPS,
    UNKNOWN,
    ;

    /**
     * The default group for this form. Unknown lands in needs-an-image along with the pills,
     * because asking for the photo is the safer error and it is one drag to change.
     */
    val defaultRequiresImage: Boolean
        get() = when (this) {
            INHALER, INJECTION, PATCH, CREAM -> false
            TABLET, HALF_TABLET, CAPSULE, LIQUID, DROPS, UNKNOWN -> true
        }

    /** Half a tablet consumes half a unit of stock at a dose. SPEC.md section 12. */
    val unitsPerDose: Double get() = if (this == HALF_TABLET) 0.5 else 1.0

    /**
     * What to say at the reference-photo step, which changes by form because not every medicine
     * is a pill (SPEC.md section 9). [second] is the other face: pills get turned over, and a
     * bottle or an inhaler gets its other side, because every medicine is enrolled from two sides.
     */
    fun referenceWording(second: Boolean): String = when (this) {
        TABLET, CAPSULE ->
            if (second) "Now turn it over." else "Place 1 pill on a dark surface."
        HALF_TABLET ->
            if (second) "Now turn it over." else "Place half a tablet on a dark surface."
        LIQUID, DROPS ->
            if (second) "Now turn the bottle round." else "Stand the bottle on a dark surface, label facing you."
        INHALER ->
            if (second) "Now turn it round." else "Stand the inhaler on a dark surface, label facing you."
        INJECTION ->
            if (second) "Now turn it over." else "Place the pen on a dark surface, label facing you."
        PATCH ->
            if (second) "Now turn it over." else "Place the patch on a dark surface."
        CREAM ->
            if (second) "Now turn it round." else "Stand the tube on a dark surface, label facing you."
        UNKNOWN ->
            if (second) "Now turn it over." else "Place it on a dark surface."
    }
}

/** Reference photos are taken of both sides, which is what makes a face-down pill matchable. */
enum class ReferenceFace { FRONT, BACK }

/** What a caregiver message is about. SPEC.md section 6 lists these and only these. */
enum class CaregiverMessageKind {
    CLEARED_WITHOUT_PASSING_CHECK,
    CLEARED_NO_PHOTO_CAMERA_UNAVAILABLE,
    DOSE_MISSED,
    STILL_AWAY,
    NEEDS_REORDERING,
}

/** Where an outbound message has got to. SPEC.md section 6, the outbox. */
enum class OutboundState { PENDING, SENT, FAILED }
