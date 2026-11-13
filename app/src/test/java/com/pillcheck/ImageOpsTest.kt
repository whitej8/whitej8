package com.pillcheck

import com.pillcheck.vision.ImageOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ImageOpsTest {

    private fun argb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `laplacian variance separates a sharp edge from a flat field`() {
        val size = 32
        val flat = FloatArray(size * size) { 128f }
        val sharp = FloatArray(size * size) { if ((it % size) < size / 2) 20f else 230f }
        val flatScore = ImageOps.laplacianVariance(flat, size, size)
        val sharpScore = ImageOps.laplacianVariance(sharp, size, size)
        assertTrue("flat should be near zero, was $flatScore", flatScore < 1f)
        assertTrue("sharp should dominate, was $sharpScore", sharpScore > flatScore * 100)
    }

    @Test
    fun `laplacian variance drops when the same edge is blurred`() {
        val size = 48
        val sharp = FloatArray(size * size) { if ((it % size) < size / 2) 20f else 230f }
        val blurred = FloatArray(size * size) { index ->
            val x = index % size
            // A soft ramp instead of a step.
            (20f + 210f * (x.toFloat() / size)).coerceIn(20f, 230f)
        }
        assertTrue(
            ImageOps.laplacianVariance(blurred, size, size) <
                ImageOps.laplacianVariance(sharp, size, size),
        )
    }

    @Test
    fun `exposure reports clipping at both ends`() {
        val gray = FloatArray(100) { if (it < 20) 255f else if (it < 40) 0f else 128f }
        val exposure = ImageOps.exposure(gray)
        assertEquals(0.20f, exposure.clippedHigh, 0.001f)
        assertEquals(0.20f, exposure.clippedLow, 0.001f)
    }

    @Test
    fun `dominant lab finds the surface, not the medicines on it`() {
        // A mostly-skin frame with a few white tablets: the surface must win.
        val pixels = IntArray(400) { if (it < 24) argb(248, 248, 248) else argb(222, 170, 140) }
        val background = ImageOps.dominantLab(pixels)
        val skin = ImageOps.rgbToLab(222, 170, 140)
        val tablet = ImageOps.rgbToLab(248, 248, 248)
        assertTrue(ImageOps.deltaE(background, skin) < 4f)
        assertTrue(ImageOps.deltaE(background, tablet) > 18f)
    }

    @Test
    fun `delta e is zero for a colour against itself`() {
        val lab = ImageOps.rgbToLab(200, 120, 90)
        assertEquals(0f, ImageOps.deltaE(lab, lab), 0.0001f)
    }

    @Test
    fun `connected components finds separate blobs and measures them`() {
        val width = 10
        val height = 10
        val mask = BooleanArray(width * height)
        // Two 2x2 squares, well apart.
        listOf(0 to 0, 6 to 6).forEach { (ox, oy) ->
            for (dy in 0..1) for (dx in 0..1) mask[(oy + dy) * width + ox + dx] = true
        }
        val blobs = ImageOps.connectedComponents(mask, width, height, minArea = 2)
        assertEquals(2, blobs.size)
        assertEquals(4, blobs.first().area)
        assertEquals(2, blobs.first().box.width)
    }

    @Test
    fun `tiny blobs below the minimum area are dropped`() {
        val width = 8
        val mask = BooleanArray(width * width)
        mask[0] = true
        assertTrue(ImageOps.connectedComponents(mask, width, width, minArea = 4).isEmpty())
    }

    @Test
    fun `circularity is highest for a filled disc`() {
        val size = 41
        val mask = BooleanArray(size * size)
        val centre = size / 2
        val radius = 16
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - centre
                val dy = y - centre
                if (dx * dx + dy * dy <= radius * radius) mask[y * size + x] = true
            }
        }
        val disc = ImageOps.connectedComponents(mask, size, size, 10).single()

        val bar = BooleanArray(size * size)
        for (y in centre - 2..centre + 2) for (x in 2 until size - 2) bar[y * size + x] = true
        val capsule = ImageOps.connectedComponents(bar, size, size, 10).single()

        assertTrue(disc.circularity > capsule.circularity)
        assertTrue(disc.aspectRatio > capsule.aspectRatio)
    }

    @Test
    fun `lab conversion keeps grey neutral and separates hues`() {
        val grey = ImageOps.rgbToLab(128, 128, 128)
        assertEquals(0f, grey[1], 0.6f)
        assertEquals(0f, grey[2], 0.6f)
        val red = ImageOps.rgbToLab(220, 40, 40)
        val blue = ImageOps.rgbToLab(40, 40, 220)
        assertTrue(red[1] > 20f)
        assertTrue(blue[2] < -20f)
    }

    @Test
    fun `histogram is normalized and distance is zero for itself`() {
        val pixels = IntArray(64) { argb(240, 240, 240) }
        val histogram = ImageOps.labHistogram(pixels, IntArray(pixels.size) { it })
        assertEquals(1f, histogram.sum(), 0.0001f)
        assertEquals(0f, ImageOps.histogramDistance(histogram, histogram), 0.0001f)
    }

    @Test
    fun `histogram distance is large for disjoint colours`() {
        val white = ImageOps.labHistogram(IntArray(32) { argb(245, 245, 245) }, IntArray(32) { it })
        val red = ImageOps.labHistogram(IntArray(32) { argb(210, 30, 30) }, IntArray(32) { it })
        assertTrue(ImageOps.histogramDistance(white, red) > 0.9f)
    }

    @Test
    fun `cosine distance is zero for identical vectors and one for orthogonal`() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(0f, 1f, 0f)
        assertEquals(0f, ImageOps.cosineDistance(a, a), 0.0001f)
        assertEquals(1f, ImageOps.cosineDistance(a, b), 0.0001f)
        assertEquals(1f, ImageOps.cosineDistance(a, FloatArray(0)), 0.0001f)
    }

    @Test
    fun `histogram of random pixels still sums to one`() {
        val random = Random(42)
        val pixels = IntArray(256) {
            argb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
        }
        val histogram = ImageOps.labHistogram(pixels, IntArray(pixels.size) { it })
        assertEquals(1f, histogram.sum(), 0.0001f)
    }
}
