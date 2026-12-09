package com.dosed.vision

import kotlin.math.abs

/**
 * The outline of a pill, which is the first thing asked about it and the only one that can rule
 * a medicine out on its own.
 *
 * **Shape, then size, then colour** (user, 2026-12-07). Shape comes first because it is the one
 * answer a phone gets right in bad light: a round tablet is not a caplet at any exposure, while
 * two white tablets photograph as the same colour and a photograph has no scale in it until
 * something known is lying next to the pills. So shape strikes candidates out, size decides
 * between what is left, and colour is consulted last, on the pairs the first two cannot separate.
 *
 * The order was arrived at the hard way. On a real dose of three tablets, mean colour put both
 * white ones nearest the same reference, and only their sizes told them apart.
 */
object Shape {

    /**
     * How far two aspect ratios may differ and still be the same shape, which is wide enough to
     * cover a tablet lying at an angle and a segmenter edge a pixel or two out.
     *
     * Deliberately generous. This gate's failure mode is striking out the right medicine, and
     * that ends in a dose reported wrong when it was right. The tolerance is set so the pairs
     * that matter are still separated: a round tablet at 1.0 against a caplet at 0.45 is nowhere
     * near it, while the two white oblongs that motivated the reorder sit at 0.49 and 0.44 and
     * are left to the size stage, which is the point.
     */
    const val TOLERANCE = 0.18

    /** What to call the outline when telling somebody what was ruled out. */
    enum class Kind { ROUND, OVAL, OBLONG }

    fun kindOf(aspect: Double): Kind = when {
        aspect >= 0.85 -> Kind.ROUND
        aspect >= 0.62 -> Kind.OVAL
        else -> Kind.OBLONG
    }

    /**
     * Whether a region of this outline could be a medicine of that one.
     *
     * Compared as a number rather than by [Kind], so a pill sitting a hair either side of a
     * boundary is not ruled out by a classification nobody can see.
     */
    fun compatible(seen: Double, reference: Double): Boolean =
        abs(seen - reference) <= TOLERANCE
}
