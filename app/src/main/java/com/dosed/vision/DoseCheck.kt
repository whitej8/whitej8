package com.dosed.vision

import com.dosed.domain.ExpectedLine

/**
 * The check.
 *
 * **Match pills against what the dose expects. When every expectation is matched exactly, the
 * dose is done. Anything else is something being wrong** (SPEC.md section 5).
 *
 * "Exactly" cuts both ways. Fewer matches than expected is a skipped pill; more is a failure too,
 * because the realistic error is not a foreign pill appearing, it is one medicine taken twice
 * while another is skipped.
 *
 * The pile itself is never counted. Matches are counted, because matching is the reliable
 * operation, and **no number measured from the pile may ever create a failure**: unaccounted-for
 * area may satisfy an expectation and may never raise a complaint. A complaint inferred from
 * something nobody can see is a failure invented out of noise.
 *
 * The limit that follows, stated rather than discovered: a pill completely hidden under another
 * cannot be caught. Nothing can see it.
 */
object DoseCheck {

    /** One enrolled medicine, with a descriptor per reference face. */
    data class Enrolled(
        val medicineId: Long,
        val name: String,
        val faces: List<Descriptor>,
        /**
         * How big this pill really is, from a reference photographed next to a card.
         *
         * Null when no card was in that photograph, which means this medicine's size was never
         * recorded and no size check can be made against it. Reported, never assumed.
         */
        val size: SizeCheck.Known? = null,
        /** Medicines this one cannot be told apart from. Checked by combined count. */
        val lookalikeIds: Set<Long> = emptySet(),
    )

    sealed interface Verdict {
        /** Every expectation matched, nothing left over. The dose closes and nothing is sent. */
        data object YouDosed : Verdict

        /**
         * Anything else.
         *
         * [headline] names the kind of failure in two words, [problem] states it flatly, and
         * [fix] is the instruction. The register is deliberate: this is a dosing error, not a
         * conversation, and wording that softens it ("something is not right") reads as a glitch
         * in the app rather than a problem with the pills in the hand (user, 2026-11-30).
         */
        data class NotRight(
            val problem: String,
            val fix: String,
            val headline: String = DOSAGE_ERROR,
        ) : Verdict {
            val spoken: String get() = if (fix.isBlank()) problem else "$problem $fix"
        }
    }

    /** The wrong pills are in the hand. */
    const val DOSAGE_ERROR = "Dosage Error!"

    /** The camera could not produce something the check can read. */
    const val PHOTO_ERROR = "Photo Error!"

    /** Nothing is wrong with the dose: the app has not been given what it needs yet. */
    const val SETUP_NEEDED = "Setup Needed"

    data class Outcome(
        val verdict: Verdict,
        /** False when the embedder was not on the phone, so the screen can say which path ran. */
        val usedEmbedder: Boolean,
        val regionsFound: Int,
        /**
         * Whether the sizes were actually checked.
         *
         * False means no scale could be established: no card in the frame, and fewer than two
         * pills whose true size is on record. The dose is not failed for that, but the screen
         * says so, because a pass that did not check size is not the same as one that did.
         */
        val sizeChecked: Boolean = false,
    )

    /**
     * [expected] is the needs-an-image group only. A medicine in the other group can never make a
     * check fail, and its absence from the photo is not an unfilled expectation.
     *
     * [enrolled] is the **whole** enrolled set, not just this dose: matching against all of it
     * costs nothing extra and produces the most useful sentence in the app, which is that a
     * medicine belongs to a different dose.
     */
    fun run(
        pixels: Pixels,
        expected: List<ExpectedLine>,
        enrolled: List<Enrolled>,
        doseName: String,
        embedderAvailable: Boolean = false,
    ): Outcome {
        // Exposure and glare first, then blur, because finding the pills needs light.
        when (val quality = QualityGate.check(pixels)) {
            is QualityGate.Result.Poor ->
                return Outcome(
                    Verdict.NotRight(quality.problem, quality.fix, PHOTO_ERROR),
                    embedderAvailable,
                    0,
                )

            QualityGate.Result.Fine -> Unit
        }

        if (enrolled.isEmpty()) {
            return Outcome(
                Verdict.NotRight(
                    "No reference photos for these medicines.",
                    "Take the reference photos first.",
                    SETUP_NEEDED,
                ),
                embedderAvailable,
                0,
            )
        }

        val lab = LabImage(pixels)
        val expectedCount = expected.sumOf { it.count }
        // Less the card, which is in the frame on purpose now and is not a pill.
        val regions = CaptureGate.pills(lab, Segmenter.regions(lab, expectedCount))
        if (regions.isEmpty()) {
            return Outcome(
                Verdict.NotRight(
                    "No pills found in the photo.",
                    "Put them on a plain surface and try again.",
                    PHOTO_ERROR,
                ),
                embedderAvailable,
                0,
            )
        }

        val largest = regions.maxOf { it.longSide }
        val described = regions.map { it to Descriptor.of(lab, it, largest) }
        val scale = CardScale.find(lab)?.mmPerPixel

        // 1. Fill by match, against the whole enrolled set, asking shape then size then colour.
        // [Match] does the ordering; what is left here is what to do with a region it could not
        // place. It used to be one nearest-descriptor lookup in which colour carried 72% of the
        // weight and size none, which named two white tablets after each other (user,
        // 2026-12-07).
        val seen = described.map { (region, descriptor) ->
            val box = OrientedBox.of(region)
            Match.Seen(
                longSidePx = box?.longSide ?: region.longSide.toDouble(),
                shortSidePx = box?.shortSide ?: region.shortSide.toDouble(),
                descriptor = descriptor,
                measurable = !region.split,
            )
        }
        val matches = Match.run(
            seen,
            enrolled.map { Match.Candidate(it.medicineId, it.name, it.faces, it.size) },
            scale,
        )

        val matchedTo = HashMap<Long, Int>()
        // Which region was matched to which medicine, kept for the size check in step 5.
        val matchedRegions = mutableListOf<Pair<Long, Segmenter.Region>>()
        val unattempted = mutableListOf<Pair<Segmenter.Region, Descriptor>>()
        var unknown = 0

        for ((index, match) in matches.withIndex()) {
            val (region, descriptor) = described[index]
            val candidate = match.candidate
            val accepted = candidate != null && when (match.decidedBy) {
                // A size that agrees is acceptance in its own right. Colour is the weaker
                // signal and the one that got this wrong, so it does not get to veto a
                // measurement that holds.
                Match.Decided.SIZE -> true
                Match.Decided.COLOUR -> match.colourDistance <= Distance.CONFIDENT
                Match.Decided.NOTHING -> false
            }
            when {
                accepted -> {
                    matchedTo[candidate!!.medicineId] =
                        (matchedTo[candidate.medicineId] ?: 0) + 1
                    matchedRegions += candidate.medicineId to region
                }

                // Not close to anything, but small or cut off at the edge: the matcher could not
                // properly attempt it, so elimination may still account for it.
                couldNotAttempt(region, pixels) -> unattempted += region to descriptor

                else -> unknown++
            }
        }

        // 2. Fill by elimination, under the boundary that keeps it from becoming a loosening: a
        // region that was attempted and matched nothing is an unknown, never a remainder.
        val shortfalls = expected.mapNotNull { line ->
            val matched = countFor(line, matchedTo, enrolled)
            (line to line.count - matched).takeIf { it.second > 0 }
        }.toMutableList()

        if (unattempted.isNotEmpty() && shortfalls.isNotEmpty()) {
            val missing = shortfalls.sumOf { it.second }
            val plausible = unattempted.count { (_, descriptor) ->
                shortfalls.any { (line, _) ->
                    val medicine = enrolled.firstOrNull { it.medicineId == line.medicineId }
                    val best = medicine?.faces?.minOfOrNull { Distance.between(descriptor, it) }
                    best != null && best <= Distance.PLAUSIBLE
                }
            }
            // The counts have to close exactly: enough unaccounted-for pills for exactly what is
            // missing, and no more.
            if (plausible == unattempted.size && unattempted.size == missing) {
                shortfalls.clear()
            }
        } else if (unattempted.isNotEmpty() && shortfalls.isEmpty()) {
            // Nothing missing and some pills could not be attempted: they are the ones already
            // accounted for, so this raises nothing. Area may only close a complaint.
            unattempted.clear()
        }

        // 3. Quantity, in both directions.
        shortfalls.firstOrNull()?.let { (line, missing) ->
            val problem = if (missing == line.count) {
                "${line.name} missing."
            } else {
                "${line.name} dosage short: ${line.count - missing} of ${line.count}."
            }
            return Outcome(
                Verdict.NotRight(problem, "Please check your dosage and try again."),
                embedderAvailable,
                regions.size,
            )
        }

        for (line in expected) {
            val matched = countFor(line, matchedTo, enrolled)
            if (matched > line.count) {
                return Outcome(
                    Verdict.NotRight(
                        "${line.name} dosage exceeded: $matched, ${line.count} expected.",
                        "Please check your dosage and try again.",
                    ),
                    embedderAvailable,
                    regions.size,
                )
            }
        }

        // A medicine from another dose, which is the most useful sentence the app has.
        val expectedIds = expected.map { it.medicineId }.toSet()
        matchedTo.keys.firstOrNull { it !in expectedIds }?.let { strayId ->
            val name = enrolled.first { it.medicineId == strayId }.name
            return Outcome(
                Verdict.NotRight(
                    "$name is not in the $doseName dose.",
                    "Please remove it and try again.",
                ),
                embedderAvailable,
                regions.size,
            )
        }

        // 4. Anything left over. The loosest wording of the three, because identifying an unknown
        // object is a different and much harder problem.
        if (unknown > 0) {
            return Outcome(
                Verdict.NotRight(
                    "Unidentified item.",
                    "Please remove it and try again.",
                ),
                embedderAvailable,
                regions.size,
            )
        }

        // 5. Size, last of all, and only on pills that have already been accepted as the right
        // pills. Nobody cares how many millimetres across a levetiracetam is; what has to hold is
        // that it is the right size next to the lamotrigine beside it (user, 2026-12-04).
        val candidates = matchedRegions
            // A blob of touching pills was reported as several regions sharing one bounding box,
            // so none of them is a measurement of one pill.
            .filterNot { (_, region) -> region.split }
            .map { (medicineId, region) ->
                val medicine = enrolled.first { it.medicineId == medicineId }
                SizeCheck.Candidate(
                    name = medicine.name,
                    seen = SizeCheck.Measured(region.longSide, region.shortSide),
                    known = medicine.size,
                )
            }

        return when (val size = SizeCheck.check(candidates, scale)) {
            is SizeCheck.Verdict.Disagrees -> Outcome(
                Verdict.NotRight(size.because, "Please check your dosage and try again."),
                embedderAvailable,
                regions.size,
                sizeChecked = true,
            )

            SizeCheck.Verdict.Agrees ->
                Outcome(Verdict.YouDosed, embedderAvailable, regions.size, sizeChecked = true)

            SizeCheck.Verdict.NotKnown ->
                Outcome(Verdict.YouDosed, embedderAvailable, regions.size, sizeChecked = false)
        }
    }

    /** Lookalikes are checked by combined count, because they cannot be separated. */
    private fun countFor(
        line: ExpectedLine,
        matched: Map<Long, Int>,
        enrolled: List<Enrolled>,
    ): Int {
        val medicine = enrolled.firstOrNull { it.medicineId == line.medicineId }
            ?: return matched[line.medicineId] ?: 0
        if (medicine.lookalikeIds.isEmpty()) return matched[line.medicineId] ?: 0
        return (matched[line.medicineId] ?: 0) +
            medicine.lookalikeIds.sumOf { matched[it] ?: 0 }
    }

    /**
     * A region the matcher could not properly attempt: cut off at the edge of the frame, or so
     * small that most of it is hidden under something else. Not "a region that matched badly",
     * which is the boundary the whole elimination rule rests on.
     */
    private fun couldNotAttempt(region: Segmenter.Region, pixels: Pixels): Boolean {
        val touchesEdge = region.left <= 1 || region.top <= 1 ||
            region.right >= pixels.width - 2 || region.bottom >= pixels.height - 2
        val tiny = region.area < pixels.size * (Segmenter.MINIMUM_AREA_FRACTION * 3)
        return touchesEdge || tiny
    }
}
