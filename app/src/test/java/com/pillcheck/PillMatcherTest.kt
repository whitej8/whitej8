package com.pillcheck

import com.pillcheck.domain.PillMatchDetail
import com.pillcheck.vision.ImageOps
import com.pillcheck.vision.PillFeatures
import com.pillcheck.vision.PillMatcher
import com.pillcheck.vision.PillReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PillMatcherTest {

    private fun features(
        seed: Int,
        relativeSize: Float = 0.2f,
        aspect: Float = 1f,
        circularity: Float = 0.9f,
    ): PillFeatures {
        val embedding = FloatArray(16) { if (it == seed % 16) 1f else 0.01f }
        val histogram = FloatArray(ImageOps.LAB_HISTOGRAM_SIZE)
        histogram[seed % histogram.size] = 1f
        return PillFeatures(embedding, histogram, aspect, circularity, relativeSize)
    }

    private fun reference(medId: String, seed: Int, halfPill: Boolean = false) =
        PillReference(medId, features(seed), halfPill)

    @Test
    fun `identical features are a confident match`() {
        val references = listOf(reference("a", 1), reference("b", 9))
        val result = PillMatcher.identify(features(1), references)
        assertEquals("a", result.medId)
        assertTrue(result.distance < PillMatcher.UNKNOWN_DISTANCE_THRESHOLD)
    }

    @Test
    fun `an unseen pill comes back unknown rather than a bad guess`() {
        val references = listOf(reference("a", 1), reference("b", 9))
        val result = PillMatcher.identify(features(5), references)
        assertNull(result.medId)
    }

    @Test
    fun `no references means everything is unknown`() {
        assertNull(PillMatcher.identify(features(1), emptyList()).medId)
    }

    @Test
    fun `distance grows as the pills diverge`() {
        val base = features(1, relativeSize = 0.20f)
        val sameButBigger = features(1, relativeSize = 0.30f)
        val different = features(7, relativeSize = 0.30f)
        assertTrue(PillMatcher.distance(base, base) < PillMatcher.distance(base, sameButBigger))
        assertTrue(
            PillMatcher.distance(base, sameButBigger) < PillMatcher.distance(base, different),
        )
    }

    @Test
    fun `relaxed shape ignores a split tablet losing its circularity`() {
        val whole = features(1, aspect = 1f, circularity = 0.95f)
        val half = features(1, aspect = 0.5f, circularity = 0.55f)
        val strict = PillMatcher.distance(whole, half, relaxShape = false)
        val relaxed = PillMatcher.distance(whole, half, relaxShape = true)
        assertTrue(relaxed < strict)
    }

    @Test
    fun `everything matching is verified`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 2, "Metformin")),
            identifications = listOf(
                PillMatcher.Identification("a", 0.05f, 0.9f),
                PillMatcher.Identification("a", 0.06f, 0.9f),
            ),
        )
        assertEquals(PillMatcher.Verdict.VERIFIED, outcome.verdict)
        assertEquals(1, outcome.details.size)
        assertEquals(PillMatchDetail.Verdict.MATCH, outcome.details.single().verdict)
    }

    @Test
    fun `a missing pill is a mismatch and says how many`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 2, "Metformin")),
            identifications = listOf(PillMatcher.Identification("a", 0.05f, 0.9f)),
        )
        assertEquals(PillMatcher.Verdict.MISMATCH, outcome.verdict)
        val detail = outcome.details.single()
        assertEquals(PillMatchDetail.Verdict.MISSING, detail.verdict)
        assertEquals(2, detail.expected)
        assertEquals(1, detail.detected)
    }

    @Test
    fun `an extra pill of an expected med is a mismatch`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 1, "Metformin")),
            identifications = listOf(
                PillMatcher.Identification("a", 0.05f, 0.9f),
                PillMatcher.Identification("a", 0.05f, 0.9f),
            ),
        )
        assertEquals(PillMatcher.Verdict.MISMATCH, outcome.verdict)
        assertEquals(PillMatchDetail.Verdict.EXTRA, outcome.details.single().verdict)
    }

    @Test
    fun `a pill the slot does not call for shows up as extra`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 1, "Metformin")),
            identifications = listOf(
                PillMatcher.Identification("a", 0.05f, 0.9f),
                PillMatcher.Identification("z", 0.05f, 0.9f),
            ),
        )
        assertEquals(PillMatcher.Verdict.MISMATCH, outcome.verdict)
        assertTrue(outcome.details.any { it.medId == "z" && it.verdict == PillMatchDetail.Verdict.EXTRA })
    }

    @Test
    fun `an unknown pill is a mismatch and is counted`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 1, "Metformin")),
            identifications = listOf(
                PillMatcher.Identification("a", 0.05f, 0.9f),
                PillMatcher.Identification(null, 0.8f, 0.9f),
            ),
        )
        assertEquals(PillMatcher.Verdict.MISMATCH, outcome.verdict)
        assertEquals(1, outcome.unknownCount)
        assertTrue(outcome.details.any { it.verdict == PillMatchDetail.Verdict.UNKNOWN })
    }

    @Test
    fun `an ambiguous pill is cant tell, not a mismatch`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 1, "Metformin")),
            // best and runner-up within the ambiguity margin
            identifications = listOf(PillMatcher.Identification("a", 0.20f, 0.22f)),
        )
        assertEquals(PillMatcher.Verdict.CANT_TELL, outcome.verdict)
        assertEquals(1, outcome.ambiguousCount)
    }

    @Test
    fun `low confidence from the segmenter forces cant tell`() {
        val outcome = PillMatcher.compare(
            expected = listOf(PillMatcher.Expectation("a", 1, "Metformin")),
            identifications = listOf(PillMatcher.Identification("a", 0.05f, 0.9f)),
            lowConfidence = true,
        )
        assertEquals(PillMatcher.Verdict.CANT_TELL, outcome.verdict)
    }

    @Test
    fun `lookalikes are only checked as a combined count`() {
        val outcome = PillMatcher.compare(
            expected = listOf(
                PillMatcher.Expectation("a", 1, "White 500"),
                PillMatcher.Expectation("b", 1, "White 250"),
            ),
            // Both read as "a": indistinguishable, but the total is right.
            identifications = listOf(
                PillMatcher.Identification("a", 0.05f, 0.9f),
                PillMatcher.Identification("a", 0.05f, 0.9f),
            ),
            lookalikeGroups = listOf(setOf("a", "b")),
        )
        assertEquals(PillMatcher.Verdict.VERIFIED, outcome.verdict)
        assertEquals(PillMatchDetail.Verdict.COUNT_ONLY, outcome.details.single().verdict)
        assertEquals(2, outcome.details.single().expected)
    }

    @Test
    fun `a lookalike group with the wrong total is still a mismatch`() {
        val outcome = PillMatcher.compare(
            expected = listOf(
                PillMatcher.Expectation("a", 1, "White 500"),
                PillMatcher.Expectation("b", 1, "White 250"),
            ),
            identifications = listOf(PillMatcher.Identification("a", 0.05f, 0.9f)),
            lookalikeGroups = listOf(setOf("a", "b")),
        )
        assertEquals(PillMatcher.Verdict.MISMATCH, outcome.verdict)
        assertEquals(PillMatchDetail.Verdict.MISSING, outcome.details.single().verdict)
    }

    @Test
    fun `lookalike detection flags two meds that cannot be separated`() {
        val references = listOf(
            reference("a", 1),
            reference("a", 1),
            reference("b", 1),
            reference("c", 11),
        )
        val pairs = PillMatcher.findLookalikes(references)
        assertEquals(1, pairs.size)
        assertEquals("a" to "b", pairs.single().first)
    }

    @Test
    fun `distinct meds are not flagged as lookalikes`() {
        val references = listOf(reference("a", 1), reference("b", 11))
        assertTrue(PillMatcher.findLookalikes(references).isEmpty())
    }
}
