package com.pillcheck.vision

import com.pillcheck.domain.PillMatchDetail

/**
 * Steps 3 and 4: identify each detected pill against her own references, then compare the set
 * to what the slot expects.
 *
 * Pure functions on top of [PillFeatures], so the decision logic -- the part that decides
 * whether she gets "Verified" or a retake -- is testable without a camera, a model or a phone.
 */
object PillMatcher {

    /** Above this combined distance a pill is Unknown rather than a bad guess. */
    const val UNKNOWN_DISTANCE_THRESHOLD = 0.34f

    /**
     * If the best and second-best meds are this close, the pill is not identified confidently.
     * That is a "Can't tell", not a mismatch: the honest answer is "retake", not "wrong pills".
     */
    const val AMBIGUITY_MARGIN = 0.06f

    /** Below this, two meds cannot be told apart at all and only their total count is checked. */
    const val LOOKALIKE_THRESHOLD = 0.12f

    private const val W_EMBEDDING = 0.55f
    private const val W_COLOUR = 0.25f
    private const val W_SIZE = 0.10f
    private const val W_ASPECT = 0.06f
    private const val W_CIRCULARITY = 0.04f

    data class Identification(
        val medId: String?,
        val distance: Float,
        /** Best distance to any *other* med; the gap is the confidence. */
        val runnerUpDistance: Float = 1f,
    ) {
        val isUnknown: Boolean get() = medId == null
        val isAmbiguous: Boolean
            get() = medId != null && (runnerUpDistance - distance) < AMBIGUITY_MARGIN
    }

    data class Expectation(
        val medId: String,
        val qty: Int,
        val name: String?,
        val halfPillAllowed: Boolean = false,
    )

    enum class Verdict { VERIFIED, MISMATCH, CANT_TELL }

    data class Outcome(
        val verdict: Verdict,
        val details: List<PillMatchDetail>,
        val unknownCount: Int,
        val ambiguousCount: Int,
    )

    /**
     * Weighted distance. The embedding carries most of it; colour is next, because a palm photo
     * reads colour far more reliably than it reads an imprint. Size is relative to palm width,
     * so holding the phone closer does not change the answer.
     *
     * [relaxShape] is set for meds she flagged as split at enrollment: half a tablet keeps its
     * colour but loses its circularity, so the shape terms stop being evidence.
     */
    fun distance(a: PillFeatures, b: PillFeatures, relaxShape: Boolean = false): Float {
        val embedding = ImageOps.cosineDistance(a.embedding, b.embedding)
        val colour = ImageOps.histogramDistance(a.labHistogram, b.labHistogram)
        val size = (ImageOps.absDiff(a.relativeSize, b.relativeSize) / SIZE_SCALE)
            .coerceIn(0f, 1f)
        val aspect = ImageOps.absDiff(a.aspectRatio, b.aspectRatio).coerceIn(0f, 1f)
        val circularity = ImageOps.absDiff(a.circularity, b.circularity).coerceIn(0f, 1f)

        val shapeWeight = if (relaxShape) SHAPE_RELAX_FACTOR else 1f
        val wSize = W_SIZE * shapeWeight
        val wAspect = W_ASPECT * shapeWeight
        val wCirc = W_CIRCULARITY * shapeWeight
        val total = W_EMBEDDING + W_COLOUR + wSize + wAspect + wCirc

        return (
            W_EMBEDDING * embedding +
                W_COLOUR * colour +
                wSize * size +
                wAspect * aspect +
                wCirc * circularity
            ) / total
    }

    /** Nearest neighbour against her references, with a distance threshold above which it is Unknown. */
    fun identify(
        features: PillFeatures,
        references: List<PillReference>,
        threshold: Float = UNKNOWN_DISTANCE_THRESHOLD,
    ): Identification {
        if (references.isEmpty()) return Identification(null, 1f)
        val bestPerMed = HashMap<String, Float>()
        for (reference in references) {
            val d = distance(features, reference.features, reference.halfPillAllowed)
            val existing = bestPerMed[reference.medId]
            if (existing == null || d < existing) bestPerMed[reference.medId] = d
        }
        val ranked = bestPerMed.entries.sortedBy { it.value }
        val best = ranked.first()
        val runnerUp = ranked.getOrNull(1)?.value ?: 1f
        return if (best.value > threshold) {
            Identification(null, best.value, runnerUp)
        } else {
            Identification(best.key, best.value, runnerUp)
        }
    }

    /**
     * Compare the detected set to the slot's expected set.
     *
     *  - all counts match  -> Verified
     *  - missing, extra or Unknown -> Mismatch
     *  - low confidence anywhere (ambiguous pill, suspected overlap, failed quality) -> Can't tell
     *
     * Meds in a lookalike group are only checked as a combined count, which is what the
     * enrollment warning promised: "These two look alike; only the total count will be checked."
     */
    fun compare(
        expected: List<Expectation>,
        identifications: List<Identification>,
        lookalikeGroups: List<Set<String>> = emptyList(),
        lowConfidence: Boolean = false,
    ): Outcome {
        val groupOf = buildMap {
            lookalikeGroups.forEachIndexed { index, group ->
                group.forEach { put(it, "group-$index") }
            }
        }
        fun key(medId: String) = groupOf[medId] ?: medId

        val expectedByKey = LinkedHashMap<String, MutableList<Expectation>>()
        expected.forEach { expectedByKey.getOrPut(key(it.medId)) { mutableListOf() }.add(it) }

        val detectedByKey = HashMap<String, Int>()
        var unknown = 0
        var ambiguous = 0
        identifications.forEach { identification ->
            if (identification.isAmbiguous) ambiguous++
            val medId = identification.medId
            if (medId == null) unknown++
            else detectedByKey[key(medId)] = (detectedByKey[key(medId)] ?: 0) + 1
        }

        val details = mutableListOf<PillMatchDetail>()
        for ((groupKey, expectations) in expectedByKey) {
            val expectedQty = expectations.sumOf { it.qty }
            val detectedQty = detectedByKey[groupKey] ?: 0
            val grouped = expectations.size > 1 || groupOf.containsValue(groupKey)
            val verdict = when {
                detectedQty == expectedQty && grouped -> PillMatchDetail.Verdict.COUNT_ONLY
                detectedQty == expectedQty -> PillMatchDetail.Verdict.MATCH
                detectedQty < expectedQty -> PillMatchDetail.Verdict.MISSING
                else -> PillMatchDetail.Verdict.EXTRA
            }
            details += PillMatchDetail(
                medId = expectations.singleOrNull()?.medId,
                medName = expectations.mapNotNull { it.name }.joinToString(" / ").ifBlank { null },
                expected = expectedQty,
                detected = detectedQty,
                verdict = verdict,
            )
        }

        // Pills identified as a med the slot does not call for at all.
        detectedByKey.keys.filterNot { expectedByKey.containsKey(it) }.forEach { extraKey ->
            details += PillMatchDetail(
                medId = extraKey.takeUnless { it.startsWith("group-") },
                medName = null,
                expected = 0,
                detected = detectedByKey.getValue(extraKey),
                verdict = PillMatchDetail.Verdict.EXTRA,
            )
        }

        if (unknown > 0) {
            details += PillMatchDetail(
                medId = null,
                medName = null,
                expected = 0,
                detected = unknown,
                verdict = PillMatchDetail.Verdict.UNKNOWN,
            )
        }

        val hasProblem = details.any {
            it.verdict == PillMatchDetail.Verdict.MISSING ||
                it.verdict == PillMatchDetail.Verdict.EXTRA ||
                it.verdict == PillMatchDetail.Verdict.UNKNOWN
        }

        val verdict = when {
            lowConfidence || ambiguous > 0 -> Verdict.CANT_TELL
            hasProblem -> Verdict.MISMATCH
            else -> Verdict.VERIFIED
        }
        return Outcome(verdict, details, unknown, ambiguous)
    }

    /**
     * Run after every enrollment: any pair of meds the matcher cannot separate gets flagged, so
     * she is told up front rather than finding out through a wrong mismatch.
     */
    fun findLookalikes(
        references: List<PillReference>,
        threshold: Float = LOOKALIKE_THRESHOLD,
    ): List<Pair<Pair<String, String>, Float>> {
        val byMed = references.groupBy { it.medId }
        val medIds = byMed.keys.sorted()
        val out = mutableListOf<Pair<Pair<String, String>, Float>>()
        for (i in medIds.indices) {
            for (j in i + 1 until medIds.size) {
                val a = byMed.getValue(medIds[i])
                val b = byMed.getValue(medIds[j])
                var best = 1f
                for (refA in a) {
                    for (refB in b) {
                        val d = distance(
                            refA.features,
                            refB.features,
                            refA.halfPillAllowed || refB.halfPillAllowed,
                        )
                        if (d < best) best = d
                    }
                }
                if (best <= threshold) out += (medIds[i] to medIds[j]) to best
            }
        }
        return out
    }

    /** Relative-size differences bigger than this are already "completely different pill". */
    private const val SIZE_SCALE = 0.25f
    private const val SHAPE_RELAX_FACTOR = 0.35f
}
