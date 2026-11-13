package com.pillcheck

import com.pillcheck.vision.ImageOps
import com.pillcheck.vision.PillFeatures
import com.pillcheck.vision.PillMatcher
import com.pillcheck.vision.PillReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PillMatcherTest {

    private fun features(seed: Int, relativeSize: Float = 1f): PillFeatures {
        val embedding = FloatArray(16) { if (it == seed % 16) 1f else 0.01f }
        val histogram = FloatArray(ImageOps.LAB_HISTOGRAM_SIZE)
        histogram[seed % histogram.size] = 1f
        return PillFeatures(embedding, histogram, 1f, 0.9f, relativeSize)
    }

    private fun reference(medId: String, seed: Int) = PillReference(medId, features(seed))

    private fun expect(medId: String, count: Int, name: String = medId) =
        PillMatcher.Expectation(medId, count, name)

    private fun found(medId: String?) = PillMatcher.Identification(medId, 0.05f, 0.9f)

    @Test
    fun `identical features are a confident match`() {
        val result = PillMatcher.identify(features(1), listOf(reference("a", 1), reference("b", 9)))
        assertEquals("a", result.medId)
        assertTrue(result.distance < PillMatcher.UNKNOWN_DISTANCE_THRESHOLD)
    }

    @Test
    fun `an unseen medicine comes back unknown rather than a bad guess`() {
        assertNull(
            PillMatcher.identify(features(5), listOf(reference("a", 1), reference("b", 9))).medId,
        )
        assertNull(PillMatcher.identify(features(1), emptyList()).medId)
    }

    @Test
    fun `everything matching is a match`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A")),
            identifications = listOf(found("a"), found("a")),
        )
        assertEquals(PillMatcher.Kind.MATCH, outcome.kind)
        assertEquals(2, outcome.takenCounts["a"])
        assertFalse(outcome.canLogPartial)
    }

    @Test
    fun `a missing medicine is missing-only and can be logged as partial`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A"), expect("b", 1, "Med B")),
            identifications = listOf(found("a"), found("a")),
        )
        assertEquals(PillMatcher.Kind.MISSING_ONLY, outcome.kind)
        assertEquals(2, outcome.takenCounts["a"])
        assertEquals(0, outcome.takenCounts["b"])
        assertTrue(outcome.canLogPartial)
    }

    @Test
    fun `missing everything cannot be logged as a partial dose`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 1, "Med A")),
            identifications = emptyList(),
        )
        assertEquals(PillMatcher.Kind.NOTHING_FOUND, outcome.kind)
        assertFalse(outcome.canLogPartial)
    }

    @Test
    fun `an extra pill of an expected medicine is too many`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 1, "Med A")),
            identifications = listOf(found("a"), found("a")),
        )
        assertEquals(PillMatcher.Kind.TOO_MANY, outcome.kind)
        assertTrue(outcome.kind.isWrongMedicine)
        assertFalse(outcome.canLogPartial)
    }

    @Test
    fun `a medicine this dose does not call for is a wrong medicine`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 1, "Med A")),
            identifications = listOf(found("a"), found("d")),
        )
        assertEquals(PillMatcher.Kind.WRONG_MEDICINE, outcome.kind)
        assertTrue(outcome.tallies.any { it.verdict == PillMatcher.Verdict.WRONG })
    }

    @Test
    fun `an unrecognised pill outranks the other complaints`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A")),
            identifications = listOf(found("a"), found(null)),
        )
        assertEquals(PillMatcher.Kind.UNKNOWN_MEDICINE, outcome.kind)
        assertTrue(outcome.kind.isWrongMedicine)
    }

    @Test
    fun `lookalikes are only checked as a combined count`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 1, "White 500"), expect("b", 1, "White 250")),
            identifications = listOf(found("a"), found("a")),
            lookalikeGroups = listOf(setOf("a", "b")),
        )
        assertEquals(PillMatcher.Kind.MATCH, outcome.kind)
        assertEquals(PillMatcher.Verdict.COUNT_ONLY, outcome.tallies.single().verdict)
        assertEquals(1, outcome.takenCounts["a"])
        assertEquals(1, outcome.takenCounts["b"])
    }

    @Test
    fun `a lookalike group with the wrong total is still missing`() {
        val outcome = PillMatcher.compare(
            expected = listOf(expect("a", 1, "White 500"), expect("b", 1, "White 250")),
            identifications = listOf(found("a")),
            lookalikeGroups = listOf(setOf("a", "b")),
        )
        assertEquals(PillMatcher.Kind.MISSING_ONLY, outcome.kind)
    }

    @Test
    fun `the count check still works with nothing enrolled`() {
        val expected = listOf(expect("a", 2, "Med A"), expect("b", 1, "Med B"))
        assertEquals(PillMatcher.Kind.MATCH, PillMatcher.compareCountsOnly(expected, 3).kind)
        assertEquals(PillMatcher.Kind.MISSING_ONLY, PillMatcher.compareCountsOnly(expected, 2).kind)
        assertEquals(PillMatcher.Kind.TOO_MANY, PillMatcher.compareCountsOnly(expected, 4).kind)
        assertEquals(PillMatcher.Kind.NOTHING_FOUND, PillMatcher.compareCountsOnly(expected, 0).kind)
    }

    @Test
    fun `a count-only shortfall credits nothing, because it cannot know what was taken`() {
        val expected = listOf(expect("a", 2, "Med A"), expect("b", 1, "Med B"))
        val short = PillMatcher.compareCountsOnly(expected, 2)
        assertEquals(0, short.takenCounts["a"])
        assertFalse(short.canLogPartial)
    }

    @Test
    fun `lookalike detection flags two medicines that cannot be separated`() {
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
    fun `distinct medicines are not flagged as lookalikes`() {
        assertTrue(
            PillMatcher.findLookalikes(listOf(reference("a", 1), reference("b", 11))).isEmpty(),
        )
    }

    @Test
    fun `relative size is measured between the pills in the frame`() {
        val base = features(1, relativeSize = 1.0f)
        val same = features(1, relativeSize = 1.05f)
        val bigger = features(1, relativeSize = 1.8f)
        assertTrue(PillMatcher.distance(base, same) < PillMatcher.distance(base, bigger))
    }
}
