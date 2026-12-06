package com.dosed

import com.dosed.vision.Distance
import com.dosed.vision.FaceCheck
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.Segmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Whether one photograph of a pill is enough.
 *
 * The person taking the photographs should not be asked for a second one out of caution, and
 * should never be left without one that the check needed. So the measurement has to separate a
 * plain tablet from a marked one on the thing that actually differs: whether the face carries
 * anything at all.
 *
 * These are synthetic pills, which is what makes them worth running: a plain disc has no
 * markings by construction, and a scored one has exactly one. Real photographs carry lighting
 * and focus with them, and the threshold wants a corpus of those before anybody trusts the
 * number.
 */
class FaceCheckTest {

    private val width = 200
    private val height = 200
    private val counter = 0xFF1B1B1B.toInt()

    /** One pill on a dark surface, optionally with a score line across it. */
    private fun pill(colour: Int, scored: Boolean = false, printed: Boolean = false): Pixels {
        val argb = IntArray(width * height) { counter }
        // Under a quarter of the frame, which is where the segmenter stops calling it a pill.
        val radius = 45.0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = (x - width / 2) / radius
                val dy = (y - height / 2) / radius
                if (hypot(dx, dy) > 1.0) continue
                argb[y * width + x] = when {
                    // A groove: a dark band through the middle, which is what an imprint is.
                    scored && abs(x - width / 2) <= 3 -> darken(colour)
                    // Printed strength: two short dark bars off centre.
                    printed && y in 96..104 && (x in 70..84 || x in 116..130) -> darken(colour)
                    else -> colour
                }
            }
        }
        return Pixels(width, height, argb)
    }

    private fun darken(colour: Int): Int {
        val r = ((colour shr 16 and 0xFF) * 0.45).toInt()
        val g = ((colour shr 8 and 0xFF) * 0.45).toInt()
        val b = ((colour and 0xFF) * 0.45).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun marking(pixels: Pixels): Double {
        val lab = LabImage(pixels)
        val region = Segmenter.regions(lab).maxByOrNull { it.area }!!
        return FaceCheck.marking(lab, region)
    }

    @Test
    fun `a plain tablet reads as flat`() {
        assertTrue(marking(pill(0xFFF2F0EA.toInt())).toString(), marking(pill(0xFFF2F0EA.toInt())) < FaceCheck.MARKED)
    }

    @Test
    fun `a plain coloured tablet reads as flat too`() {
        // Colour is not marking: a pink tablet with nothing on it is still one tone.
        assertTrue(marking(pill(0xFFE59AA8.toInt())) < FaceCheck.MARKED)
    }

    @Test
    fun `a scored tablet reads as marked`() {
        assertTrue(marking(pill(0xFFF2F0EA.toInt(), scored = true)) >= FaceCheck.MARKED)
    }

    @Test
    fun `printing on the face reads as marked`() {
        assertTrue(marking(pill(0xFFF2F0EA.toInt(), printed = true)) >= FaceCheck.MARKED)
    }

    @Test
    fun `a plain pill with nothing like it needs only the one photograph`() {
        assertEquals(FaceCheck.Verdict.OneIsEnough, FaceCheck.verdict(marking = 1.2, nearest = 0.40))
    }

    @Test
    fun `a marked pill is asked to be turned over`() {
        val verdict = FaceCheck.verdict(marking = 9.0, nearest = 0.40)

        assertTrue(verdict is FaceCheck.Verdict.TurnItOver)
        assertTrue((verdict as FaceCheck.Verdict.TurnItOver).because.contains("marked"))
    }

    @Test
    fun `a plain pill that looks like another in the dose is asked for anyway`() {
        // Two white tablets. Flat faces both, and telling them apart is the whole job.
        val verdict = FaceCheck.verdict(marking = 0.9, nearest = Distance.LOOKALIKE - 0.01)

        assertTrue(verdict is FaceCheck.Verdict.TurnItOver)
        assertTrue((verdict as FaceCheck.Verdict.TurnItOver).because.contains("looks like"))
    }

    @Test
    fun `nothing else in the dose means nothing to be confused with`() {
        assertEquals(FaceCheck.Verdict.OneIsEnough, FaceCheck.verdict(marking = 1.0, nearest = null))
    }
}
