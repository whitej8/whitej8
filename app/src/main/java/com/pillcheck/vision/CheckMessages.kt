package com.pillcheck.vision

/**
 * The retake copy from the spec, in one place. Pure string building, so the wording she actually
 * reads is unit-testable.
 */
object CheckMessages {

    const val TOUCHING = "Some pills are touching. Spread them out so each is separate."

    const val NOTHING_FOUND =
        "Can't see the medicines. Put them on a surface that isn't the same colour."

    fun forComparison(comparison: PillMatcher.Comparison, namesById: Map<String, String>): String? =
        when (comparison.kind) {
            PillMatcher.Kind.MATCH -> null

            PillMatcher.Kind.NOTHING_FOUND -> NOTHING_FOUND

            PillMatcher.Kind.MISSING_ONLY -> buildString {
                append("Found ${comparison.foundTotal}, expected ${comparison.expectedTotal}. ")
                append("Missing: ${missingList(comparison)}.")
                if (comparison.canLogPartial) append(" Retake, or Log partial dose.")
            }

            PillMatcher.Kind.TOO_MANY -> buildString {
                append("Found ${comparison.foundTotal}, expected ${comparison.expectedTotal}. ")
                append("Extra: ${extraList(comparison)}.")
            }

            PillMatcher.Kind.WRONG_MEDICINE -> {
                val wrong = comparison.tallies.filter { it.verdict == PillMatcher.Verdict.WRONG }
                val count = wrong.sumOf { it.found }
                val sawNames = wrong.mapNotNull { it.medId?.let(namesById::get) }
                    .ifEmpty { listOf("something else") }
                val expectedNames = comparison.tallies
                    .filter { it.expected > 0 }
                    .mapNotNull { it.name }
                buildString {
                    append(pills(count))
                    append(" isn't part of this dose. ")
                    append("Expected ${expectedNames.joinToString(", ")}, ")
                    append("saw ${sawNames.joinToString(", ")}.")
                }
            }

            PillMatcher.Kind.UNKNOWN_MEDICINE -> {
                val count = comparison.tallies
                    .filter { it.verdict == PillMatcher.Verdict.UNKNOWN }
                    .sumOf { it.found }
                "${pills(count)} doesn't match any of your medicines. " +
                    "If your prescription changed, update it in Meds."
            }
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
