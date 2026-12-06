package com.dosed.vision

/**
 * Whether there is anything in the frame worth photographing.
 *
 * The cameras used to fire on stillness alone: about a second without movement and the shutter
 * went, whatever was in front of the lens. A phone lying on a table is perfectly still, so the
 * walkthrough opened and immediately took a photograph of the carpet (user, 2026-12-04).
 *
 * A cheque-deposit app does not do that. It runs its detector on the preview and presses the
 * shutter once it has found a cheque. This is the same idea built out of the parts that are
 * already here: [Segmenter] for the objects, [CardScale] for the ruler.
 *
 * **It gates on the contents, never on the verdict.** Waiting for the pills to *match* would be a
 * stronger gate and a far worse one: the wrong pill would leave the camera sitting there doing
 * nothing and saying nothing, and a silent failure is the one outcome this app exists to prevent.
 * So the gate asks whether there is something to photograph, and the check still says afterwards
 * whether it was the right something.
 */
object CaptureGate {

    sealed interface Verdict {
        /** Take it. */
        data object Ready : Verdict

        /**
         * Not yet, with what to say on screen while it waits.
         *
         * A line per thing being scanned for, and each line turns into what was found as soon as
         * it is found: "Scanning for quarter", then "Quarter found", over "Scanning for
         * medication", then "Medication found, both sides" (user, 2026-12-05). A screen that only
         * ever says what is missing leaves somebody holding a phone over a pill with no idea
         * whether anything is being seen at all, and no idea which half of it to fix.
         */
        data class Wait(val lines: List<String>) : Verdict {
            constructor(vararg lines: String) : this(lines.toList())

            val say: String get() = lines.joinToString("\n")
        }
    }

    /**
     * What is said while each thing is still being looked for, and once it has been found.
     *
     * The reference is named from the moment the camera opens, because the person named it on
     * the screen before this one: "Scanning for quarter" is a report on the search, not a demand
     * (user, 2026-12-05).
     */
    fun scanningFor(reference: SizeReference): String = "Scanning for ${reference.label}"

    fun found(reference: SizeReference): String =
        "${reference.label.replaceFirstChar { it.uppercase() }} found"

    const val SCANNING_FOR_PILLS = "Scanning for medication"

    /** Which face is which is nobody's business; how many are down is worth saying. */
    const val ONE_SIDE = "Medication found, 1 side"
    const val BOTH_SIDES = "Medication found, both sides"

    /**
     * After long enough looking, the frame is the problem rather than the waiting.
     *
     * A coin's denomination cannot be read off a photograph at this size, so the app knows which
     * coin only because it was named on the screen before the camera. When it cannot find that
     * coin, the useful thing to say is not "still scanning": it is that whatever is down there is
     * not being recognised, and another card or coin will work (user, 2026-12-04).
     */
    const val UNRECOGNIZED =
        "I can't recognize your size reference. Please use another card or coin."

    /** The dose check: pills in the frame, and nothing else asked for. */
    fun forDose(lab: LabImage): Verdict =
        if (pillRegions(lab).isEmpty()) {
            Verdict.Wait(SCANNING_FOR_PILLS)
        } else {
            Verdict.Ready
        }

    /**
     * A reference photograph: the pill, and whatever is measuring it.
     *
     * The ruler is required rather than preferred. A reference taken without one has no size on
     * record and that medicine can never be size checked, and size is the only thing separating
     * two strengths of the same tablet (SPEC.md section 5). Insisting costs a few seconds once,
     * at setup; letting it through costs the size check for as long as that medicine is taken.
     *
     * The reference is reported first, because it is the one of the two that can be wrong rather
     * than merely missing, and it is named rather than called "the reference": the person said
     * what they were using on the screen before this one, and it is the thing in their hand.
     */
    fun forReference(
        lab: LabImage,
        reference: SizeReference = SizeReference.CARD,
    ): Verdict {
        val pills = pillRegions(lab, reference)
        val ruler = Ruler.find(lab, reference)
        if (pills.isNotEmpty() && ruler != null) return Verdict.Ready

        return Verdict.Wait(
            if (ruler == null) scanningFor(reference) else found(reference),
            when (pills.size) {
                0 -> SCANNING_FOR_PILLS
                // Which face is the front is nobody's business but the matcher's: two pills
                // down means both sides are on record, whichever way round they went.
                1 -> ONE_SIDE
                else -> BOTH_SIDES
            },
        )
    }

    /**
     * The regions that could be a pill: everything the segmenter found, less the card and less
     * everything lying on it.
     *
     * **Every caller that treats a region as a pill goes through this.** The card is pale, solid
     * and frequently the largest thing in the frame, so "the biggest region" was the card in a
     * reference photograph, and the dose check would have counted it as another pill.
     *
     * Nothing on the card is a pill either. A card is not one flat colour: it has printing, a
     * chip and a shine along it, each of which is a separate piece the segmenter finds and each
     * of which is about the size of a tablet. On the second frame off the phone, the chip and a
     * letter of the printing were counted as two more pills beside the one real one (user,
     * 2026-12-04), which at dose time is two pills nobody took. A piece whose middle falls inside
     * the card's outline belongs to the card.
     */
    fun pills(
        lab: LabImage,
        regions: List<Segmenter.Region>,
        reference: SizeReference = SizeReference.CARD,
    ): List<Segmenter.Region> {
        // A card is thrown out on shape alone, wherever it is: it is never a pill. A coin is the
        // same shape as a tablet, so only the one actually found as the ruler is excluded.
        val rest = regions.filterNot { CardScale.looksLikeACard(it) }
        val ruler = Ruler.region(lab, reference)?.let { OrientedBox.outline(it) } ?: return rest
        return rest.filterNot { region ->
            OrientedBox.contains(
                ruler,
                (region.left + region.right) / 2.0,
                (region.top + region.bottom) / 2.0,
            )
        }
    }

    fun pillRegions(
        lab: LabImage,
        reference: SizeReference = SizeReference.CARD,
    ): List<Segmenter.Region> = pills(lab, Segmenter.regions(lab), reference)
}
