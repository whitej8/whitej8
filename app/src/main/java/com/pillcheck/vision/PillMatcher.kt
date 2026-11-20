package com.pillcheck.vision

/**
 * Steps 4 and 6: the count check, which always applies, and best-effort per-pill identity
 * against their own enrollment.
 *
 * Pure functions, so the part that decides whether they get "dose logged" or a retake is
 * testable without a camera, a model or a phone.
 */
object PillMatcher {

    /** Above this combined distance a medicine is Unknown rather than a bad guess. */
    const val UNKNOWN_DISTANCE_THRESHOLD = 0.34f

    /** Best and runner-up this close means the pill was not identified confidently. */
    const val AMBIGUITY_MARGIN = 0.06f

    /** Below this, two medicines cannot be told apart and only their total count is checked. */
    const val LOOKALIKE_THRESHOLD = 0.12f

    private const val W_EMBEDDING = 0.55f
    private const val W_COLOUR = 0.25f
    private const val W_SIZE = 0.10f
    private const val W_ASPECT = 0.06f
    private const val W_CIRCULARITY = 0.04f
    private const val SIZE_SCALE = 0.35f
    private const val SHAPE_RELAX_FACTOR = 0.35f

    data class Identification(
        val medId: String?,
        val distance: Float,
        val runnerUpDistance: Float = 1f,
    ) {
        val isUnknown: Boolean get() = medId == null
        val isAmbiguous: Boolean
            get() = medId != null && (runnerUpDistance - distance) < AMBIGUITY_MARGIN
    }

    data class Expectation(
        val medId: String,
        val count: Int,
        val name: String,
        val halfPill: Boolean = false,
    )

    enum class Verdict { MATCH, MISSING, EXTRA, WRONG, UNKNOWN, COUNT_ONLY }

    data class Tally(
        val medId: String?,
        val name: String?,
        val expected: Int,
        val found: Int,
        val verdict: Verdict,
    ) {
        val delta: Int get() = found - expected
    }

    /**
     * What the result screen shows. Ordered most alarming first, because the twice-in-a-row
     * text covers extra, wrong and unknown but not missing or image quality.
     */
    enum class Kind {
        MATCH,

        /** Everything found is correct, something is missing. The one case that can be logged. */
        MISSING_ONLY,

        TOO_MANY,
        WRONG_MEDICINE,
        UNKNOWN_MEDICINE,

        /** Nothing stood out from the surface at all. */
        NOTHING_FOUND;

        /** Counts toward the two-wrong-photos text. */
        val isWrongMedicine: Boolean
            get() = this == TOO_MANY || this == WRONG_MEDICINE || this == UNKNOWN_MEDICINE
    }

    data class Comparison(
        val kind: Kind,
        val tallies: List<Tally>,
        /** Per medicine, how many of the prescribed units were actually present. */
        val takenCounts: Map<String, Int>,
        val foundTotal: Int,
        val expectedTotal: Int,
        val ambiguousCount: Int,
    ) {
        /**
         * Only a missing-only result can be logged as a partial dose, and only when something
         * was actually taken -- "partial" with nothing in the photo would be a missed dose
         * dressed up as a taken one.
         */
        val canLogPartial: Boolean
            get() = kind == Kind.MISSING_ONLY && takenCounts.values.any { it > 0 }
    }

    /**
     * Weighted distance. The embedding carries most of it; colour is next, because a phone photo
     * reads colour far more reliably than an imprint.
     *
     * [relaxShape] exists only for legacy half-pill references. Half pills are now enrolled as
     * their own reference set, so the shape terms stay evidence rather than being discounted.
     */
    fun distance(a: PillFeatures, b: PillFeatures, relaxShape: Boolean = false): Float {
        val embedding = ImageOps.cosineDistance(a.embedding, b.embedding)
        val colour = ImageOps.histogramDistance(a.labHistogram, b.labHistogram)
        val size = (ImageOps.absDiff(a.relativeSize, b.relativeSize) / SIZE_SCALE).coerceIn(0f, 1f)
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
     * Compare what was photographed against what the dose expects.
     *
     * Medicines in a lookalike group are only checked as a combined count, which is what the
     * enrollment warning promised.
     */
    fun compare(
        expected: List<Expectation>,
        identifications: List<Identification>,
        lookalikeGroups: List<Set<String>> = emptyList(),
    ): Comparison {
        val groupOf = buildMap {
            lookalikeGroups.forEachIndexed { index, group ->
                group.forEach { put(it, "group-$index") }
            }
        }
        fun key(medId: String) = groupOf[medId] ?: medId

        val expectedByKey = LinkedHashMap<String, MutableList<Expectation>>()
        expected.forEach { expectedByKey.getOrPut(key(it.medId)) { mutableListOf() }.add(it) }

        val foundByKey = HashMap<String, Int>()
        var unknown = 0
        var ambiguous = 0
        identifications.forEach { identification ->
            if (identification.isAmbiguous) ambiguous++
            val medId = identification.medId
            if (medId == null) unknown++ else foundByKey[key(medId)] = (foundByKey[key(medId)] ?: 0) + 1
        }

        val tallies = mutableListOf<Tally>()
        val takenCounts = LinkedHashMap<String, Int>()
        var anyMissing = false
        var anyExtra = false

        for ((groupKey, group) in expectedByKey) {
            val expectedCount = group.sumOf { it.count }
            val foundCount = foundByKey[groupKey] ?: 0
            val grouped = group.size > 1 || groupOf.containsValue(groupKey)
            val verdict = when {
                foundCount == expectedCount && grouped -> Verdict.COUNT_ONLY
                foundCount == expectedCount -> Verdict.MATCH
                foundCount < expectedCount -> Verdict.MISSING.also { anyMissing = true }
                else -> Verdict.EXTRA.also { anyExtra = true }
            }
            tallies += Tally(
                medId = group.singleOrNull()?.medId,
                name = group.map { it.name }.distinct().joinToString(" / "),
                expected = expectedCount,
                found = foundCount,
                verdict = verdict,
            )
            // Credit the group's found units back to its medicines in prescription order.
            var remaining = foundCount
            for (expectation in group) {
                val credited = minOf(remaining, expectation.count)
                takenCounts[expectation.medId] = credited
                remaining -= credited
            }
        }

        // Identified as one of their medicines, but not one this dose calls for.
        var anyWrong = false
        foundByKey.keys.filterNot { expectedByKey.containsKey(it) }.forEach { wrongKey ->
            anyWrong = true
            tallies += Tally(
                medId = wrongKey.takeUnless { it.startsWith("group-") },
                name = null,
                expected = 0,
                found = foundByKey.getValue(wrongKey),
                verdict = Verdict.WRONG,
            )
        }

        if (unknown > 0) {
            tallies += Tally(null, null, 0, unknown, Verdict.UNKNOWN)
        }

        val foundTotal = identifications.size
        val expectedTotal = expected.sumOf { it.count }

        val kind = when {
            foundTotal == 0 && expectedTotal > 0 -> Kind.NOTHING_FOUND
            unknown > 0 -> Kind.UNKNOWN_MEDICINE
            anyWrong -> Kind.WRONG_MEDICINE
            anyExtra -> Kind.TOO_MANY
            anyMissing -> Kind.MISSING_ONLY
            else -> Kind.MATCH
        }

        return Comparison(
            kind = kind,
            tallies = tallies,
            takenCounts = takenCounts,
            foundTotal = foundTotal,
            expectedTotal = expectedTotal,
            ambiguousCount = ambiguous,
        )
    }

    /**
     * A count-only comparison, used before a medicine has references and for lookalike pairs.
     * The count check always applies, so this is the floor the app never drops below.
     */
    fun compareCountsOnly(expected: List<Expectation>, foundTotal: Int): Comparison {
        val expectedTotal = expected.sumOf { it.count }
        val tallies = expected.map {
            Tally(it.medId, it.name, it.count, it.count, Verdict.COUNT_ONLY)
        }
        val kind = when {
            foundTotal == 0 && expectedTotal > 0 -> Kind.NOTHING_FOUND
            foundTotal < expectedTotal -> Kind.MISSING_ONLY
            foundTotal > expectedTotal -> Kind.TOO_MANY
            else -> Kind.MATCH
        }
        // Without identity there is no way to say which medicine is missing, so a short count
        // credits nothing: a partial dose has to know what was actually taken.
        val taken = if (kind == Kind.MATCH) {
            expected.associate { it.medId to it.count }
        } else {
            expected.associate { it.medId to 0 }
        }
        return Comparison(kind, tallies, taken, foundTotal, expectedTotal, 0)
    }

    /** Run after every enrollment, so they are warned before a wrong mismatch happens. */
    fun findLookalikes(
        references: List<PillReference>,
        threshold: Float = LOOKALIKE_THRESHOLD,
    ): List<Pair<Pair<String, String>, Float>> {
        val byMed = references.groupBy { it.medId }
        val medIds = byMed.keys.sorted()
        val out = mutableListOf<Pair<Pair<String, String>, Float>>()
        for (i in medIds.indices) {
            for (j in i + 1 until medIds.size) {
                var best = 1f
                for (refA in byMed.getValue(medIds[i])) {
                    for (refB in byMed.getValue(medIds[j])) {
                        val d = distance(refA.features, refB.features)
                        if (d < best) best = d
                    }
                }
                if (best <= threshold) out += (medIds[i] to medIds[j]) to best
            }
        }
        return out
    }
}
