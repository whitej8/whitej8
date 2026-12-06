package com.dosed.vision

import kotlin.math.sqrt

/**
 * Whether one photograph of a pill is enough, or the other side is needed too.
 *
 * **A pill at dose time lands whichever way up it falls**, and nobody is going to turn them over
 * to help the camera (user, 2026-12-03). So the question this answers is not "is this a good
 * photo" but "will what the camera sees in the handful match what is stored here, whichever face
 * is showing".
 *
 * Two things make a second face necessary:
 *
 * 1. **The face is marked.** An imprint, a score line or printed text means the two sides do not
 *    look alike, so a pill lying the other way up is an unknown object. A plain face means both
 *    sides look much the same and one photograph covers both.
 * 2. **Another medicine in the same dose looks like it.** Two that cannot be separated on this
 *    face might be separable on the other one, and a check that cannot tell them apart is the
 *    failure this app exists to avoid.
 *
 * Where it cannot tell, it asks. An extra photograph costs one tap during setup; a pill that will
 * not match costs a failed dose, every day, until somebody works out why.
 */
object FaceCheck {

    /**
     * Lightness spread inside the pill, above which the face counts as marked.
     *
     * **Unvalidated.** It is a starting point chosen so that a plain tablet passes and an
     * imprinted one does not, and it wants a corpus of real photographs before it is trusted.
     * Being wrong in the asking direction costs a photograph, which is why it is set low.
     */
    const val MARKED = 4.0

    /**
     * How close another medicine's stored face has to be before the other side is wanted. This is
     * [Distance.LOOKALIKE], deliberately: the pair the matcher would refuse to separate is
     * exactly the pair worth another photograph.
     */
    const val TOO_CLOSE = Distance.LOOKALIKE

    /** What to do after a face has been photographed. */
    sealed interface Verdict {
        /** Both sides look much the same, and nothing else in the dose looks like it. */
        data object OneIsEnough : Verdict

        /** @param because what to tell the person, in their words, not the measurement's. */
        data class TurnItOver(val because: String) : Verdict
    }

    /**
     * @param marking from [marking], for the face just taken
     * @param nearest the smallest distance to another medicine in the same dose, or null when
     *   there is nothing else to be confused with
     */
    fun verdict(marking: Double, nearest: Double?): Verdict {
        if (nearest != null && nearest <= TOO_CLOSE) {
            return Verdict.TurnItOver("Another pill in this dose looks like this one.")
        }
        if (marking >= MARKED) {
            return Verdict.TurnItOver("This side is marked, so the other side will not match it.")
        }
        return Verdict.OneIsEnough
    }

    /**
     * How marked the face is: the spread of lightness across the pill, rim excluded.
     *
     * The rim is excluded because every pill has one and it is the strongest edge in the frame,
     * so including it would make every face look marked. What is left is the face itself, where
     * an imprint reads as shadow and a plain tablet reads as one flat tone.
     *
     * Measured over the whole middle of the pill and not only over the pixels the segmenter kept,
     * because the printing is exactly what the segmenter drops: black ink on a white tablet is
     * further from the tablet than the dark surface it is lying on, so the face arrives with its
     * markings cut out of it and reads as perfectly flat. The middle of a pill's box is inside
     * the pill for any round, oval or oblong shape, so nothing of the surface is let in.
     */
    fun marking(lab: LabImage, region: Segmenter.Region): Double {
        val inside = interior(region, lab.pixels.width, lab.pixels.height)
        if (inside.size < MINIMUM_PIXELS) return 0.0

        var sum = 0.0
        for (index in inside) sum += lab.l[index]
        val mean = sum / inside.size

        var squares = 0.0
        for (index in inside) {
            val delta = lab.l[index] - mean
            squares += delta * delta
        }
        return sqrt(squares / inside.size)
    }

    /** Fewer than this and the measurement means nothing, so it reports flat rather than marked. */
    const val MINIMUM_PIXELS = 400

    /**
     * The middle of the region, as a fraction of its own box. Keeping the centre rather than
     * eroding pixel by pixel keeps this cheap and scale free, which matters because a reference
     * photograph is taken at whatever distance the person held the phone.
     */
    const val INTERIOR = 0.68

    private fun interior(region: Segmenter.Region, width: Int, height: Int): IntArray {
        val insetX = ((region.width * (1.0 - INTERIOR)) / 2.0).toInt()
        val insetY = ((region.height * (1.0 - INTERIOR)) / 2.0).toInt()
        val left = (region.left + insetX).coerceIn(0, width - 1)
        val right = (region.right - insetX).coerceIn(0, width - 1)
        val top = (region.top + insetY).coerceIn(0, height - 1)
        val bottom = (region.bottom - insetY).coerceIn(0, height - 1)
        if (right < left || bottom < top) return IntArray(0)

        val inside = IntArray((right - left + 1) * (bottom - top + 1))
        var at = 0
        for (y in top..bottom) {
            for (x in left..right) {
                inside[at++] = y * width + x
            }
        }
        return inside
    }
}
