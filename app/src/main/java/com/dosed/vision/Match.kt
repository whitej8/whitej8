package com.dosed.vision

/**
 * Which pill in the photograph is which.
 *
 * **Shape, then size, then colour** (user, 2026-12-07). [Shape] says why that order. This is
 * where it happens:
 *
 *  1. **Shape rules candidates out.** A medicine whose reference outline is not this pill's
 *     outline is struck from the list and takes no further part. Nothing is scored here; a
 *     candidate either survives or it does not.
 *  2. **Size decides between the survivors.** A dose photograph has no ruler in it, so there is
 *     no scale until the pills are named, and naming them is the question. The way out is that
 *     every pill in one frame was photographed at one distance: a pill matched to a reference of
 *     known size proposes a scale for the whole frame, and the right set of names is the one
 *     whose proposals agree. Every pairing of a region with a medicine is tried as a hypothesis
 *     and the one that leaves every region closest to a known size wins.
 *  3. **Colour breaks the ties size cannot.** Two medicines of one shape and one size, or any
 *     medicine whose reference was photographed without a ruler, fall through to the old
 *     descriptor distance.
 *
 * It replaces a single nearest-descriptor lookup in which colour carried 72% of the weight,
 * shape 28% and size none at all. On a real dose of three tablets that order named the two white
 * ones after each other; this order gets them right with the correct reading scoring four times
 * clear of the nearest wrong one.
 */
object Match {

    /**
     * How much better the best size agreement has to be than the next before size is allowed to
     * settle the question on its own.
     *
     * Measured rather than guessed: on the dose this was built for, the correct reading sat
     * about four times clear of the nearest wrong one across two shots taken a second apart,
     * while the absolute error moved by a point and a half between the same two frames. The
     * ratio is the stable quantity, so the ratio is what decides. Below this, size has not
     * separated anything and colour is asked.
     */
    const val SIZE_MARGIN = 1.4

    /** One region of the photograph, as much of it as the matcher can use. */
    data class Seen(
        /**
         * The long and short sides of the pill's own box, not the upright one around it. A caplet
         * lying at 45 degrees fills an upright box nearly square, which reads as a round tablet
         * and would be struck out by the shape gate.
         */
        val longSidePx: Double,
        val shortSidePx: Double,
        val descriptor: Descriptor,
        /** False for a region cut out of a blob of touching pills: its box is the blob's. */
        val measurable: Boolean = true,
    )

    /** One enrolled medicine, as much of it as the matcher can use. */
    data class Candidate(
        val medicineId: Long,
        val name: String,
        val faces: List<Descriptor>,
        /** Null when this medicine's reference was photographed with no ruler beside it. */
        val size: SizeCheck.Known? = null,
    )

    /** Which stage settled a region, which is worth knowing when a dose is reported wrong. */
    enum class Decided { SIZE, COLOUR, NOTHING }

    data class Result(
        val candidate: Candidate?,
        val decidedBy: Decided,
        /** The winner's descriptor distance, still the acceptance test on the colour path. */
        val colourDistance: Double,
        /** How far the winner's size was out, as a fraction. Null when size could not be used. */
        val sizeError: Double? = null,
        /** How many medicines the shape gate struck out before anything else was asked. */
        val ruledOutByShape: Int = 0,
    )

    /**
     * @param scale millimetres per pixel when a card or coin is in the frame, which removes the
     *   need to infer it and lets a dose of one pill be checked
     */
    fun run(
        seen: List<Seen>,
        candidates: List<Candidate>,
        scale: Double? = null,
    ): List<Result> {
        // 1. Shape.
        val survivors = seen.map { region ->
            candidates.filter { candidate ->
                candidate.faces.isEmpty() || candidate.faces.any {
                    Shape.compatible(region.descriptor.aspect, it.aspect)
                }
            }
        }

        // 2. Size.
        val frameScale = scale ?: inferScale(seen, survivors)

        return seen.indices.map { i ->
            val region = seen[i]
            val left = survivors[i]
            val struck = candidates.size - left.size
            if (left.isEmpty()) {
                return@map Result(null, Decided.NOTHING, 1.0, ruledOutByShape = struck)
            }

            val sized = if (frameScale == null || !region.measurable) {
                emptyList()
            } else {
                left.mapNotNull { candidate ->
                    candidate.size?.let { candidate to error(region, it, frameScale) }
                }.sortedBy { it.second }
            }

            val best = sized.firstOrNull()
            val runnerUp = sized.getOrNull(1)
            val decidedBySize = best != null &&
                best.second <= SizeCheck.CONSISTENCY_TOLERANCE &&
                (runnerUp == null || runnerUp.second >= best.second * SIZE_MARGIN)

            if (decidedBySize) {
                Result(
                    candidate = best!!.first,
                    decidedBy = Decided.SIZE,
                    colourDistance = colourDistance(region, best.first),
                    sizeError = best.second,
                    ruledOutByShape = struck,
                )
            } else {
                // 3. Colour, over whatever shape left standing. Where size narrowed the field
                // without settling it, colour chooses inside that narrower field rather than
                // reopening the ones size already found impossible.
                val field = sized.filter { it.second <= SizeCheck.CONSISTENCY_TOLERANCE }
                    .map { it.first }
                    .ifEmpty { left }
                val winner = field.minByOrNull { colourDistance(region, it) }!!
                Result(
                    candidate = winner,
                    decidedBy = Decided.COLOUR,
                    colourDistance = colourDistance(region, winner),
                    sizeError = sized.firstOrNull { it.first === winner }?.second,
                    ruledOutByShape = struck,
                )
            }
        }
    }

    /**
     * The scale the pile implies about itself.
     *
     * Every pairing of a measurable region with a medicine of known size proposes one. The
     * proposal that leaves every other region nearest a size it could actually be is the one
     * the frame was taken at. Two measurable regions at the least, because one pill paired with
     * itself proposes its own answer and proves nothing.
     */
    private fun inferScale(seen: List<Seen>, survivors: List<List<Candidate>>): Double? {
        val usable = seen.indices.filter { seen[it].measurable && seen[it].longSidePx > 0 }
        if (usable.size < 2) return null

        val hypotheses = usable.flatMap { i ->
            survivors[i].mapNotNull { it.size?.lengthMm?.div(seen[i].longSidePx) }
        }.filter { it > 0.0 }
        if (hypotheses.isEmpty()) return null

        return hypotheses.minByOrNull { candidateScale ->
            usable.sumOf { i ->
                survivors[i].mapNotNull { candidate ->
                    candidate.size?.let { error(seen[i], it, candidateScale) }
                }.minOrNull() ?: 1.0
            }
        }
    }

    /**
     * How far a region is from a known size at a given scale, as a fraction of that size.
     *
     * Both sides, and the worse of the two. Length alone is what the check used to use, and it
     * is the weaker half of the measurement: the two white tablets that prompted all of this
     * differ by 7% along their length and 18% across their width.
     */
    internal fun error(seen: Seen, known: SizeCheck.Known, scale: Double): Double {
        val length = kotlin.math.abs(seen.longSidePx * scale - known.lengthMm) / known.lengthMm
        val width = kotlin.math.abs(seen.shortSidePx * scale - known.widthMm) / known.widthMm
        return kotlin.math.max(length, width)
    }

    private fun colourDistance(seen: Seen, candidate: Candidate): Double =
        candidate.faces.minOfOrNull { Distance.between(seen.descriptor, it) } ?: 1.0
}
