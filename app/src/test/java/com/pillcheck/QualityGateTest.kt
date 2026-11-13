package com.pillcheck

import com.pillcheck.vision.QualityGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QualityGateTest {

    private val size = 48

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** A palm filling the frame with a textured tablet in the middle. */
    private fun palmWithTablet(sharp: Boolean): IntArray {
        val random = Random(7)
        return IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            val inTablet = x in 20..27 && y in 20..27
            when {
                inTablet && sharp -> argb(250, 250, 250)
                inTablet -> argb(210, 190, 175)
                else -> {
                    val jitter = if (sharp) random.nextInt(40) else 0
                    argb(200 + jitter / 2, 150 + jitter / 3, 125)
                }
            }
        }
    }

    @Test
    fun `a well-lit frame with no palm in it is rejected as no palm`() {
        val pixels = IntArray(size * size) { argb(60, 60, 255) }
        val result = QualityGate().check(pixels, size, size)
        assertFalse(result.passed)
        assertEquals(QualityGate.Reason.NO_PALM, result.reason)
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
    fun `a flat, featureless palm is rejected as blurry`() {
        val result = QualityGate().check(palmWithTablet(sharp = false), size, size)
        assertFalse(result.passed)
        assertEquals(QualityGate.Reason.BLUR, result.reason)
    }

    @Test
    fun `a sharp palm with a tablet passes`() {
        val result = QualityGate().check(palmWithTablet(sharp = true), size, size)
        assertTrue("rejected with ${result.reason}, blur=${result.blurVariance}", result.passed)
        assertTrue(result.palmFraction > QualityGate.MIN_PALM_FRACTION)
    }
}
