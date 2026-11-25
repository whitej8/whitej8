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
        /** Medicines this one cannot be told apart from. Checked by combined count. */
        val lookalikeIds: Set<Long> = emptySet(),
    )

    sealed interface Verdict {
        /** Every expectation matched, nothing left over. The dose closes and nothing is sent. */
        data object YouDosed : Verdict

        /**
         * Anything else. [problem] is what could not be matched, by name where there is a name,
         * and [fix] is the one change that would put it right.
         */
        data class NotRight(val problem: String, val fix: String) : Verdict {
            val spoken: String get() = if (fix.isBlank()) problem else "$problem $fix"
        }
    }

    data class Outcome(
        val verdict: Verdict,
        /** False when the embedder was not on the phone, so the screen can say which path ran. */
        val usedEmbedder: Boolean,
        val regionsFound: Int,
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
                return Outcome(Verdict.NotRight(quality.problem, quality.fix), embedderAvailable, 0)

            QualityGate.Result.Fine -> Unit
        }

        if (enrolled.isEmpty()) {
            return Outcome(
                Verdict.NotRight(
                    "There is nothing to compare these against yet.",
                    "Take the reference photos first.",
                ),
                embedderAvailable,
                0,
            )
        }

        val lab = LabImage(pixels)
        val expectedCount = expected.sumOf { it.count }
        val regions = Segmenter.regions(lab, expectedCount)
        if (regions.isEmpty()) {
            return Outcome(
                Verdict.NotRight(
                    "No pills could be made out.",
                    "Put them on a surface that is not the same colour as they are.",
                ),
                embedderAvailable,
                0,
            )
        }

        val largest = regions.maxOf { it.longSide }
        val described = regions.map { it to Descriptor.of(lab, it, largest) }

        // 1. Fill by match, against the whole enrolled set.
        val matchedTo = HashMap<Long, Int>()
        val unattempted = mutableListOf<Pair<Segmenter.Region, Descriptor>>()
        var unknown = 0

        for ((region, descriptor) in described) {
            val best = enrolled
                .map { it to it.faces.minOfOrNull { face -> Distance.between(descriptor, face) } }
                .filter { it.second != null }
                .minByOrNull { it.second!! }

            val distance = best?.second
            when {
                best == null || distance == null -> unknown++

                distance <= Distance.CONFIDENT ->
                    matchedTo[best.first.medicineId] = (matchedTo[best.first.medicineId] ?: 0) + 1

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
                "${line.name} not matched."
            } else {
                "Only ${line.count - missing} of ${line.count} ${line.name} matched."
            }
            return Outcome(
                Verdict.NotRight(problem, "Check the handful against the list."),
                embedderAvailable,
                regions.size,
            )
        }

        for (line in expected) {
            val matched = countFor(line, matchedTo, enrolled)
            if (matched > line.count) {
                return Outcome(
                    Verdict.NotRight(
                        "$matched ${line.name} matched, ${line.count} expected.",
                        "Put one back.",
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
                Verdict.NotRight("$name is not in the $doseName dose.", "Put it back."),
                embedderAvailable,
                regions.size,
            )
        }

        // 4. Anything left over. The loosest wording of the three, because identifying an unknown
        // object is a different and much harder problem.
        if (unknown > 0) {
            return Outcome(
                Verdict.NotRight(
                    "Something here is not one of your medicines.",
                    "Take it out.",
                ),
                embedderAvailable,
                regions.size,
            )
        }

        return Outcome(Verdict.YouDosed, embedderAvailable, regions.size)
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
