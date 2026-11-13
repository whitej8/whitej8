package com.pillcheck

import com.pillcheck.vision.Homography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The organizer fill check depends on flattening a photo of a box that is never square-on, so
 * the projective maths gets its own tests.
 */
class HomographyTest {

    private fun pt(x: Float, y: Float) = Homography.Pt(x, y)

    @Test
    fun `an identity mapping maps every corner to itself`() {
        val square = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f))
        val h = Homography.compute(square, square)
        assertNotNull(h)
        square.forEach { point ->
            val mapped = Homography.apply(h!!, point.x, point.y)
            assertEquals(point.x, mapped.x, 0.001f)
            assertEquals(point.y, mapped.y, 0.001f)
        }
    }

    @Test
    fun `a skewed quad maps onto a rectangle`() {
        val skewed = listOf(pt(12f, 8f), pt(92f, 20f), pt(88f, 76f), pt(8f, 64f))
        val rectangle = listOf(pt(0f, 0f), pt(100f, 0f), pt(100f, 50f), pt(0f, 50f))
        val h = Homography.compute(skewed, rectangle)
        assertNotNull(h)
        skewed.forEachIndexed { index, point ->
            val mapped = Homography.apply(h!!, point.x, point.y)
            assertEquals(rectangle[index].x, mapped.x, 0.01f)
            assertEquals(rectangle[index].y, mapped.y, 0.01f)
        }
    }

    @Test
    fun `a degenerate quad is refused rather than producing nonsense`() {
        val collapsed = listOf(pt(0f, 0f), pt(0f, 0f), pt(0f, 0f), pt(0f, 0f))
        assertNull(Homography.compute(collapsed, collapsed))
        assertNull(Homography.compute(listOf(pt(0f, 0f)), listOf(pt(0f, 0f))))
    }

    @Test
    fun `warping a skewed grid recovers the cells`() {
        // Paint by inverse mapping, so every pixel inside the quad gets a colour and the test
        // is not measuring gaps left by a sparse forward map.
        val width = 120
        val height = 90
        val quad = Homography.Quad(pt(10f, 8f), pt(106f, 18f), pt(100f, 78f), pt(8f, 68f))
        val toFlat = Homography.compute(
            quad.points(),
            listOf(pt(0f, 0f), pt(40f, 0f), pt(40f, 20f), pt(0f, 20f)),
        )!!

        val pixels = IntArray(width * height) { 0xFF101010.toInt() }
        for (y in 0 until height) {
            for (x in 0 until width) {
                val flat = Homography.apply(toFlat, x.toFloat(), y.toFloat())
                if (flat.x < 0f || flat.x >= 40f || flat.y < 0f || flat.y >= 20f) continue
                val band = (flat.x / 10f).toInt()
                pixels[y * width + x] =
                    if (band % 2 == 0) 0xFFF0F0F0.toInt() else 0xFF202020.toInt()
            }
        }

        val flat = Homography.warp(pixels, width, height, quad, 40, 20)
        assertNotNull(flat)

        fun luma(x: Int, y: Int): Int = (flat!![y * 40 + x] shr 16) and 0xFF
        assertTrue("band 0 should be light, was ${luma(5, 10)}", luma(5, 10) > 150)
        assertTrue("band 1 should be dark, was ${luma(15, 10)}", luma(15, 10) < 110)
        assertTrue("band 2 should be light, was ${luma(25, 10)}", luma(25, 10) > 150)
        assertTrue("band 3 should be dark, was ${luma(35, 10)}", luma(35, 10) < 110)
    }

    @Test
    fun `quad edge estimates describe its shape`() {
        val wide = Homography.Quad(pt(0f, 0f), pt(100f, 0f), pt(100f, 20f), pt(0f, 20f))
        assertEquals(100f, wide.widthEstimate, 0.01f)
        assertEquals(20f, wide.heightEstimate, 0.01f)
        assertTrue(wide.widthEstimate > wide.heightEstimate)
    }
}
