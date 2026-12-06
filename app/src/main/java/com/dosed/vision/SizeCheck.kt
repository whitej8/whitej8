package com.dosed.vision

import kotlin.math.abs
import kotlin.math.max

/**
 * Whether the pills in the hand are the right size, checked last and against each other.
 *
 * **Size is checked after identity, not instead of it.** Colour and the embedder decide which
 * reference each pill in the frame belongs to. This then asks whether the sizes that follow from
 * those answers are possible. Nobody cares how many millimetres across a levetiracetam is; what
 * has to hold is that it is the right size next to the lamotrigine sitting beside it (user,
 * 2026-12-04).
 *
 * That phrasing turns into one number. A pill matched to a reference whose true size is known
 * implies a scale for the whole photograph: the reference's length in millimetres over the pill's
 * length in pixels. Every pill in one frame was photographed at one distance, so every pill must
 * imply the same scale. If two of them disagree, at least one is not the pill it was matched to.
 * No card is needed for that, and the pile measures itself.
 *
 * A card in the frame gives the scale outright, which covers the case the pile cannot: a dose of
 * one pill has nothing to be measured against.
 *
 * **A disagreement fails the dose.** This is the one place where the usual preference for recall
 * is inverted, and the reason is the error it guards against. A false failure costs one tap on I
 * DOSED. A false pass on a 20 mg that should have been a 10 mg is silent, and an overdose is not
 * recoverable. Where no scale can be established at all the answer is [Verdict.NotKnown], which
 * the screen reports rather than treating as a pass.
 */
object SizeCheck {

    /**
     * How far a measured pill may be from its reference: 8% of its length, or half a millimetre,
     * whichever is the larger allowance.
     *
     * The fraction carries the segmentation and scale error, which both scale with the pill. The
     * floor stops a very small tablet from being held to a tolerance finer than the pixels can
     * resolve.
     *
     * **Neither number is validated.** Like every threshold in the matcher, it waits on a corpus
     * of real photographs. For the pair that motivated it, a lamotrigine 100 and a 150 differ by
     * about two millimetres, which this separates with room to spare.
     */
    const val TOLERANCE_FRACTION = 0.08
    const val TOLERANCE_MM = 0.5

    /** One pill as the segmenter found it, in pixels. */
    data class Measured(val longSidePx: Int, val shortSidePx: Int)

    /** One pill as its reference photograph recorded it, in millimetres. */
    data class Known(val lengthMm: Double, val widthMm: Double)

    /**
     * @param name what to call this pill when saying what is wrong with it
     * @param known null when this medicine's reference was photographed without a card, so its
     *   true size was never recorded
     */
    data class Candidate(val name: String, val seen: Measured, val known: Known?)

    sealed interface Verdict {
        /** Every size that could be checked was right. */
        data object Agrees : Verdict

        /**
         * Nothing could be measured: no card in the frame, and fewer than two pills whose true
         * size is on record. Not a pass.
         */
        data object NotKnown : Verdict

        /** @param because one sentence naming the pill and what was wrong with its size */
        data class Disagrees(val because: String) : Verdict
    }

    /**
     * @param cardScale millimetres per pixel from [CardScale], when a card was in the frame
     */
    fun check(candidates: List<Candidate>, cardScale: Double? = null): Verdict {
        val measurable = candidates.filter { it.known != null && it.seen.longSidePx > 0 }
        if (measurable.isEmpty()) return Verdict.NotKnown

        if (cardScale != null && cardScale > 0.0) return absolute(measurable, cardScale)
        if (measurable.size < 2) return Verdict.NotKnown
        return consistent(measurable)
    }

    /** With a card, each pill is measured outright and compared to what it should be. */
    private fun absolute(candidates: List<Candidate>, mmPerPixel: Double): Verdict {
        for (candidate in candidates) {
            val known = candidate.known ?: continue
            val seenMm = candidate.seen.longSidePx * mmPerPixel
            val allowed = toleranceFor(known.lengthMm)
            if (abs(seenMm - known.lengthMm) > allowed) {
                return Verdict.Disagrees(
                    "${candidate.name} measures ${format(seenMm)} mm, and should be " +
                        "${format(known.lengthMm)} mm.",
                )
            }
        }
        return Verdict.Agrees
    }

    /**
     * Without a card, the pills are the ruler: each implies a scale for the frame, and they all
     * have to imply the same one.
     */
    private fun consistent(candidates: List<Candidate>): Verdict {
        val scales = candidates.map { candidate ->
            candidate to (candidate.known!!.lengthMm / candidate.seen.longSidePx)
        }
        val smallest = scales.minBy { it.second }
        val largest = scales.maxBy { it.second }
        if (smallest.second <= 0.0) return Verdict.NotKnown

        // Two pills implying scales this far apart cannot both be what they were matched to.
        val spread = largest.second / smallest.second
        if (spread - 1.0 <= TOLERANCE_FRACTION) return Verdict.Agrees

        // Which of the two is wrong is not knowable from the sizes alone, so both are named. The
        // screen is telling somebody to look, not delivering a verdict on one pill.
        return Verdict.Disagrees(
            "${largest.first.name} and ${smallest.first.name} are not the right sizes next to " +
                "each other. One of them is not the pill it looks like.",
        )
    }

    fun toleranceFor(lengthMm: Double): Double = max(lengthMm * TOLERANCE_FRACTION, TOLERANCE_MM)

    /** One decimal place: a tenth of a millimetre is finer than anything here can resolve. */
    private fun format(value: Double): String {
        val tenths = Math.round(value * 10.0)
        return "${tenths / 10}.${tenths % 10}"
    }
}
