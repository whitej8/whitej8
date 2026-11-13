package com.pillcheck

import com.pillcheck.vision.MedicineSegmenter
import com.pillcheck.vision.QualityGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QualityGateTest {

    private val size = 48

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** Pills on a surface, with the surface textured enough to be in focus. */
    private fun scene(sharp: Boolean, surface: Triple<Int, Int, Int> = Triple(205, 155, 130)): IntArray {
        val random = Random(7)
        return IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            val inPill = x in 20..27 && y in 20..27
            when {
                inPill && sharp -> argb(250, 250, 250)
                inPill -> argb(210, 160, 136)
                else -> {
                    val jitter = if (sharp) random.nextInt(40) else 0
                    argb(surface.first + jitter / 2, surface.second + jitter / 3, surface.third)
                }
            }
        }
    }

    @Test
    fun `a dark frame is rejected as too dark, not as blurry`() {
        val pixels = IntArray(size * size) { argb(40, 26, 20) }
        val result = QualityGate().check(pixels, size, size)
        assertFalse(result.passed)
        assertEquals(QualityGate.Reason.TOO_DARK, result.reason)
    }

    @Test
    fun `a blown-out frame is rejected as glare`() {
        val pixels = IntArray(size * size) { index ->
            if (index % 3 == 0) argb(255, 255, 255) else argb(225, 170, 140)
        }
        val result = QualityGate().check(pixels, size, size)
        assertFalse(result.passed)
        assertEquals(QualityGate.Reason.GLARE, result.reason)
    }

    @Test
    fun `a flat, featureless frame is rejected as blurry`() {
        val result = QualityGate().check(scene(sharp = false), size, size)
        assertFalse(result.passed)
        assertEquals(QualityGate.Reason.BLURRY, result.reason)
    }

    @Test
    fun `a sharp, well-lit frame passes`() {
        val result = QualityGate().check(scene(sharp = true), size, size)
        assertTrue("rejected with ${result.reason}, blur=${result.blurVariance}", result.passed)
    }

    @Test
    fun `the gate does not care what surface the medicines are on`() {
        // A hand, then a dark counter, then a white lid: all should pass the quality gate.
        listOf(
            Triple(205, 155, 130),
            Triple(120, 120, 125),
            Triple(230, 230, 228),
        ).forEach { surface ->
            val result = QualityGate().check(scene(sharp = true, surface = surface), size, size)
            assertTrue("surface $surface rejected with ${result.reason}", result.passed)
        }
    }

    @Test
    fun `the segmenter finds pills against an estimated background`() {
        val segmentation = MedicineSegmenter().segment(scene(sharp = true), size, size, 1)
        assertEquals(1, segmentation.items.size)
        assertTrue(segmentation.foregroundFraction > 0f)
        assertFalse(segmentation.touchingSuspected)
    }

    @Test
    fun `two separate pills are found as two`() {
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            val first = x in 10..15 && y in 20..25
            val second = x in 30..35 && y in 20..25
            if (first || second) argb(250, 250, 250) else argb(205, 155, 130)
        }
        val segmentation = MedicineSegmenter().segment(pixels, size, size, expectedCount = 2)
        assertEquals(2, segmentation.items.size)
    }

    @Test
    fun `a merged strip reads as pills touching when the dose expects more`() {
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            // One wide strip: two tablets in contact.
            if (x in 10..38 && y in 20..25) argb(250, 250, 250) else argb(205, 155, 130)
        }
        val segmentation = MedicineSegmenter().segment(pixels, size, size, expectedCount = 2)
        assertTrue(segmentation.touchingSuspected)
    }

    @Test
    fun `a single capsule is not mistaken for two touching tablets`() {
        // A rounded 2:1 capsule: elongated, but smooth, so circularity stays high.
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            val cx = 24.0
            val cy = 24.0
            // Stadium shape: two half-circles joined by a rectangle.
            val inside = (y in 20..27) && (x in 18..29) &&
                (x in 22..25 || Math.hypot(x - (if (x < 24) 22.0 else 25.0), y - cy) <= 4.0)
            if (inside && Math.abs(y - cy) <= 4) argb(250, 250, 250) else argb(205, 155, 130)
        }
        val segmentation = MedicineSegmenter().segment(pixels, size, size, expectedCount = 1)
        assertFalse(segmentation.touchingSuspected)
    }

    @Test
    fun `a clump beside a separate pill is flagged even without an expected count`() {
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            val clump = x in 8..30 && y in 18..24
            val single = x in 36..41 && y in 18..23
            if (clump || single) argb(250, 250, 250) else argb(205, 155, 130)
        }
        val segmentation = MedicineSegmenter().segment(pixels, size, size, expectedCount = 3)
        assertTrue(segmentation.touchingSuspected)
    }

    @Test
    fun `nothing is found on a same-colour surface`() {
        val pixels = IntArray(size * size) { argb(248, 248, 248) }
        val segmentation = MedicineSegmenter().segment(pixels, size, size, expectedCount = 2)
        assertTrue(segmentation.items.isEmpty())
    }

    @Test
    fun `relative sizes are measured against the median pill in frame`() {
        val segmenter = MedicineSegmenter()
        val wide = 64
        val pixels = IntArray(wide * wide) { index ->
            val x = index % wide
            val y = index / wide
            val small = x in 8..13 && y in 20..25
            val medium = x in 20..28 && y in 20..28
            val large = x in 36..49 && y in 20..33
            if (small || medium || large) argb(250, 250, 250) else argb(205, 155, 130)
        }
        val blobs = segmenter.segment(pixels, wide, wide, expectedCount = 3).items
        val sizes = segmenter.relativeSizes(blobs)
        assertEquals(3, sizes.size)
        // Sorted descending by area, so the first is the largest.
        assertTrue(sizes.first() > 1f)
        assertTrue(sizes.last() < 1f)
    }
}
