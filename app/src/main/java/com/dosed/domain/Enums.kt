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

    /**
     * A manual review: the check did not pass and the person confirmed the pills themselves.
     *
     * **The stored name stays as it is.** It is written into every row of the dose log on every
     * phone already, and renaming it would make those rows unreadable. What it is called on
     * screen and in the export is [com.dosed.domain.LogCsv.label] (user, 2026-12-02).
     */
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

    /**
     * Whether the pills went in: the check passed, or the person reviewed them and said so.
     *
     * Both end on the same screen, because both are a dose taken. Only the statuses that are
     * not a dose at all leave without a word (user, 2026-12-02).
     */
    val isDosed: Boolean get() = this == TAKEN || this == CLEARED_BY_HAND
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
    fun referenceWording(
        second: Boolean,
        ruler: String = "card",
        /**
         * The medicine, named and with its strength: "folic acid 1 mg".
         *
         * The instruction said "Put 2 pills down", and somebody read it as 2 of whatever was to
         * hand and laid every bottle out on the table (user, 2026-12-07). It is 2 of one
         * medicine, and the only way to say which one is to say which one. The title bar above
         * says it too, and that was not enough: the sentence is what gets read.
         */
        item: String = "pills",
    ): String = when (this) {
        TABLET, CAPSULE ->
            if (second) "Now turn the $item over, $ruler still beside it."
            else "Put 2 $item down with your $ruler, one face up and one face down."
        HALF_TABLET ->
            if (second) "Now turn the $item over, $ruler still beside it."
            else "Put the half $item down with your $ruler beside it."
        LIQUID, DROPS ->
            if (second) "Now turn the $item bottle round, $ruler still beside it."
            else "Stand the $item bottle with your $ruler beside it, label facing you."
        INHALER ->
            if (second) "Now turn the $item inhaler round, $ruler still beside it."
            else "Stand the $item inhaler with your $ruler beside it, label facing you."
        INJECTION ->
            if (second) "Now turn the $item pen over, $ruler still beside it."
            else "Put the $item pen down with your $ruler beside it, label facing you."
        PATCH ->
            if (second) "Now turn the $item patch over, $ruler still beside it."
            else "Put the $item patch down with your $ruler beside it."
        CREAM ->
            if (second) "Now turn the $item tube round, $ruler still beside it."
            else "Stand the $item tube with your $ruler beside it, label facing you."
        UNKNOWN ->
            if (second) "Now turn the $item over, $ruler still beside it."
            else "Put the $item down with your $ruler beside it."
    }

    /**
     * The other way of doing it, for the forms where there is one.
     *
     * Two pills in one photograph is the suggestion, not the requirement: somebody with one pill
     * left in the bottle is not being asked to find another. Both ways are on the screen at once,
     * because a suggestion that reads as a rule leaves that person stuck (user, 2026-12-04).
     *
     * Not offered for a half tablet: a half is flat on one side, so two of them lying down are
     * not two faces, and asking for a second one would be asking for nothing (user, 2026-12-04).
     */
    fun referenceAlternative(second: Boolean): String? = when {
        second -> null
        this == TABLET || this == CAPSULE ->
            "Or if you prefer, put 1 down and I'll ask for a 2nd photo of its other side."
        else -> null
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

    /** The person asked, at the camera, with the photograph of what is in their hand. */
    REQUESTED_ASSISTANCE,
}

/** Where an outbound message has got to. SPEC.md section 6, the outbox. */
enum class OutboundState { PENDING, SENT, FAILED }
