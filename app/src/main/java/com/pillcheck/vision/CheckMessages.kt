package com.pillcheck.vision

/**
 * The retake copy from the spec, in one place. Pure string building, so the wording they actually
 * reads is unit-testable.
 */
object CheckMessages {

    const val TOUCHING = "Pills are touching. Separate them."

    const val NOTHING_FOUND = "No pills found. Use a surface of a different colour."

    /**
     * What is wrong with this photo, named rather than described.
     *
     * The medicines that were accounted for are not mentioned: a mismatch can be dangerous, and
     * the one thing worth reading at that moment is which medicine is not there. "Kepra 100 mg
     * not found" is a fact that can be acted on; a sentence about how many pills were seen and
     * how many were expected is a puzzle to solve while holding a handful of tablets.
     */
    fun forComparison(comparison: PillMatcher.Comparison, namesById: Map<String, String>): String? =
        when (comparison.kind) {
            PillMatcher.Kind.MATCH -> null

            PillMatcher.Kind.NOTHING_FOUND -> NOTHING_FOUND

            PillMatcher.Kind.MISSING_ONLY -> notFound(comparison)

            // A wrong medicine can mean either of two different things, and saying the wrong
            // one is worse than saying nothing: a prescribed medicine that is not there, or
            // everything prescribed present plus something extra that is not part of the dose.
            PillMatcher.Kind.WRONG_MEDICINE -> {
                val unaccounted = unaccountedNames(comparison)
                if (unaccounted.isNotEmpty()) {
                    "${unaccounted.joinToString(", ")} not found."
                } else {
                    val extra = comparison.tallies
                        .filter { it.verdict == PillMatcher.Verdict.WRONG }
                        .mapNotNull { it.medId?.let(namesById::get) }
                    if (extra.isEmpty()) {
                        val count = comparison.tallies
                            .filter { it.verdict == PillMatcher.Verdict.WRONG }
                            .sumOf { it.found }
                        "${pills(count)} not part of this dose."
                    } else {
                        "${extra.joinToString(", ")} is not part of this dose."
                    }
                }
            }

            PillMatcher.Kind.TOO_MANY ->
                "${pills(comparison.foundTotal - comparison.expectedTotal)} too many."

            PillMatcher.Kind.UNKNOWN_MEDICINE -> {
                val count = comparison.tallies
                    .filter { it.verdict == PillMatcher.Verdict.UNKNOWN }
                    .sumOf { it.found }
                "${pills(count)} not recognised."
            }
        }

    /**
     * "Kepra 100 mg not found." Only the medicines that are unaccounted for: either absent, or
     * present as something that did not match what is on file for them.
     */
    fun notFound(comparison: PillMatcher.Comparison): String {
        val names = unaccountedNames(comparison)
        if (names.isEmpty()) {
            val short = (comparison.expectedTotal - comparison.foundTotal).coerceAtLeast(1)
            return "${pills(short)} not found."
        }
        return "${names.joinToString(", ")} not found."
    }

    /**
     * The prescribed medicines this photo does not account for: short by at least one, or
     * present as something that did not match what is on file. A medicine that is all there
     * never appears, because at a failed check it is not the thing worth reading.
     */
    private fun unaccountedNames(comparison: PillMatcher.Comparison): List<String> =
        comparison.tallies
            .filter { it.expected > 0 && it.found < it.expected }
            .map { tally ->
                val short = (tally.expected - tally.found).coerceAtLeast(1)
                val name = tally.name ?: "medicine"
                if (short > 1) "$short × $name" else name
            }

    /** "1 × Med B" or "1 × Med B, 2 × Med C". */
    fun missingList(comparison: PillMatcher.Comparison): String = comparison.tallies
        .filter { it.verdict == PillMatcher.Verdict.MISSING }
        .joinToString(", ") { "${-it.delta} × ${it.name ?: "medicine"}" }
        .ifBlank { "${comparison.expectedTotal - comparison.foundTotal} medicines" }

    fun extraList(comparison: PillMatcher.Comparison): String = comparison.tallies
        .filter { it.verdict == PillMatcher.Verdict.EXTRA }
        .joinToString(", ") { "${it.delta} × ${it.name ?: "medicine"}" }
        .ifBlank { "${comparison.foundTotal - comparison.expectedTotal} medicines" }

    /** Medicines not taken, for the partial-dose text. */
    fun notTakenList(
        expectedCounts: Map<String, Int>,
        takenCounts: Map<String, Int>,
        namesById: Map<String, String>,
    ): String = expectedCounts.entries
        .mapNotNull { (medId, expected) ->
            val outstanding = expected - (takenCounts[medId] ?: 0)
            if (outstanding <= 0) null else {
                val name = namesById[medId] ?: "medicine"
                if (outstanding == expected) name else "$outstanding × $name"
            }
        }
        .joinToString(", ")
        .ifBlank { "some medicines" }

    private fun pills(count: Int): String =
        if (count == 1) "1 pill" else "$count pills"
}
