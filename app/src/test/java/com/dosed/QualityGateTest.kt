package com.dosed

import com.dosed.vision.Pixels
import com.dosed.vision.QualityGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate the app's own instructions used to fail.
 *
 * A pill goes on a **dark** surface, because that is what the segmenter wants. The gate then took
 * the mean luma of the whole frame, so that surface was most of the measurement and a well lit
 * pill on black read as too dark to see. The same flatness could read as blur, since a black
 * field has no edges in it. Both were found with a real pill and a real card on a real black
 * background, where the shutter simply never fired (user, 2026-12-04).
 */
class QualityGateTest {

    private val width = 400
    private val height = 300
    private val black = 12
    private val pale = 240

    private fun grey(value: Int): Int {
        val v = value.coerceIn(0, 255)
        return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    private class Frame(val width: Int, val height: Int, background: Int) {
        val argb = IntArray(width * height) { background }

        fun box(left: Int, top: Int, boxWidth: Int, boxHeight: Int, colour: Int) {
            for (y in top until (top + boxHeight).coerceAtMost(height)) {
                for (x in left until (left + boxWidth).coerceAtMost(width)) {
                    argb[y * width + x] = colour
                }
            }
        }

        fun pixels(): Pixels = Pixels(width, height, argb)
    }

    private fun onBlack(): Frame = Frame(width, height, grey(black))

    @Test
    fun `a lit pill and card on a black surface pass`() {
        val frame = onBlack()
        frame.box(20, 20, 214, 135, grey(pale))
        frame.box(300, 220, 40, 30, grey(pale))

        assertEquals(QualityGate.Result.Fine, QualityGate.check(frame.pixels()))
    }

    /** The exact failure: no card, so the lit part of the frame is one small pill. */
    @Test
    fun `a lit pill alone on a black surface is not too dark`() {
        val frame = onBlack()
        frame.box(180, 130, 46, 36, grey(pale))

        assertEquals(QualityGate.Result.Fine, QualityGate.check(frame.pixels()))
    }

    @Test
    fun `a dark room is still too dark`() {
        val frame = onBlack()
        // There, but barely lit: the pill is as dim as the surface it is on.
        frame.box(180, 130, 46, 36, grey(40))

        val result = QualityGate.check(frame.pixels())

        assertTrue(result is QualityGate.Result.Poor)
        assertTrue((result as QualityGate.Result.Poor).problem.contains("dark", ignoreCase = true))
    }

    /** One bright speck is not a lit subject, however bright it is. */
    @Test
    fun `a single highlight does not pass a dark frame`() {
        val frame = onBlack()
        frame.box(200, 150, 8, 8, grey(255))

        assertTrue(QualityGate.check(frame.pixels()) is QualityGate.Result.Poor)
    }

    @Test
    fun `glare is still glare`() {
        val frame = onBlack()
        frame.box(0, 0, width, 60, grey(255))

        val result = QualityGate.check(frame.pixels())

        assertTrue(result is QualityGate.Result.Poor)
        assertTrue((result as QualityGate.Result.Poor).problem.contains("Glare"))
    }

    /** No edge anywhere in the lit part: a smooth ramp is what an out of focus pill looks like. */
    @Test
    fun `a lit area with no edges in it is not sharp`() {
        val frame = Frame(width, height, grey(black))
        for (y in 0 until height) {
            for (x in 0 until width) {
                frame.argb[y * width + x] = grey(60 + x * 180 / width)
            }
        }

        val result = QualityGate.check(frame.pixels())

        assertTrue(result is QualityGate.Result.Poor)
        assertTrue((result as QualityGate.Result.Poor).problem.contains("sharp"))
    }

    /** The surface is excluded from the sharpness measurement, not just from the light one. */
    @Test
    fun `sharpness is measured on the lit pixels`() {
        val frame = onBlack()
        frame.box(20, 20, 214, 135, grey(pale))
        val pixels = frame.pixels()

        assertTrue(QualityGate.sharpness(pixels, litAbove = 120.0) > QualityGate.sharpness(pixels))
    }
}
