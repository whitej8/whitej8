package com.dosed

import com.dosed.vision.SizeCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The size check, on the case that motivated it.
 *
 * A lamotrigine 100 and a lamotrigine 150 are the same colour and the same shape. In this user's
 * own 8 AM dose they sit side by side, which is exactly the arrangement that makes them
 * separable: each implies a scale for the photograph, and holding two 150s makes those scales
 * disagree.
 */
class SizeCheckTest {

    // Roughly life size: about 9 mm and about 11 mm across their long axis.
    private val hundred = SizeCheck.Known(lengthMm = 9.0, widthMm = 9.0)
    private val hundredFifty = SizeCheck.Known(lengthMm = 11.0, widthMm = 11.0)

    /** A frame at about 12.8 pixels per millimetre, which is a hand's width at 1080p. */
    private fun pixels(mm: Double) = SizeCheck.Measured(
        longSidePx = Math.round(mm * 12.8).toInt(),
        shortSidePx = Math.round(mm * 12.8).toInt(),
    )

    @Test
    fun `the right two pills agree with each other`() {
        val verdict = SizeCheck.check(
            listOf(
                SizeCheck.Candidate("Lamotrigine 100 mg", pixels(9.0), hundred),
                SizeCheck.Candidate("Lamotrigine 150 mg", pixels(11.0), hundredFifty),
            ),
        )

        assertEquals(SizeCheck.Verdict.Agrees, verdict)
    }

    @Test
    fun `two of the larger pill is caught with no card in the frame`() {
        // Both pills are 11 mm, but one of them was matched to the 9 mm reference. The implied
        // scales are then 9/141 and 11/141, which is a 22% disagreement.
        val verdict = SizeCheck.check(
            listOf(
                SizeCheck.Candidate("Lamotrigine 100 mg", pixels(11.0), hundred),
                SizeCheck.Candidate("Lamotrigine 150 mg", pixels(11.0), hundredFifty),
            ),
        )

        assertTrue(verdict.toString(), verdict is SizeCheck.Verdict.Disagrees)
    }

    @Test
    fun `a whole frame photographed closer still agrees`() {
        // Every pill twice the pixels: a nearer camera, not a different pill. Nothing may fail
        // for that reason, which is the point of checking them against each other.
        val verdict = SizeCheck.check(
            listOf(
                SizeCheck.Candidate("Lamotrigine 100 mg", pixels(18.0), hundred),
                SizeCheck.Candidate("Lamotrigine 150 mg", pixels(22.0), hundredFifty),
            ),
        )

        assertEquals(SizeCheck.Verdict.Agrees, verdict)
    }

    @Test
    fun `one pill alone cannot be measured without a card`() {
        val verdict = SizeCheck.check(
            listOf(SizeCheck.Candidate("Lamotrigine 150 mg", pixels(11.0), hundredFifty)),
        )

        assertEquals(SizeCheck.Verdict.NotKnown, verdict)
    }

    @Test
    fun `one pill alone is measured when a card is in the frame`() {
        val mmPerPixel = 1.0 / 12.8

        assertEquals(
            SizeCheck.Verdict.Agrees,
            SizeCheck.check(
                listOf(SizeCheck.Candidate("Lamotrigine 150 mg", pixels(11.0), hundredFifty)),
                cardScale = mmPerPixel,
            ),
        )

        val wrong = SizeCheck.check(
            listOf(SizeCheck.Candidate("Lamotrigine 150 mg", pixels(9.0), hundredFifty)),
            cardScale = mmPerPixel,
        )
        assertTrue(wrong.toString(), wrong is SizeCheck.Verdict.Disagrees)
        assertTrue(
            (wrong as SizeCheck.Verdict.Disagrees).because,
            wrong.because.contains("Lamotrigine 150 mg"),
        )
    }

    @Test
    fun `a medicine whose reference was never measured is not checked`() {
        val verdict = SizeCheck.check(
            listOf(
                SizeCheck.Candidate("Magnesium", pixels(14.0), known = null),
                SizeCheck.Candidate("Folic acid", pixels(6.0), known = null),
            ),
        )

        assertEquals(SizeCheck.Verdict.NotKnown, verdict)
    }

    @Test
    fun `the tolerance has a floor so a small tablet is not held to sub pixel accuracy`() {
        // 8% of a 4 mm tablet is 0.32 mm, finer than the floor, so the floor applies.
        assertEquals(SizeCheck.TOLERANCE_MM, SizeCheck.toleranceFor(4.0), 1e-9)
        assertEquals(1.6, SizeCheck.toleranceFor(20.0), 1e-9)
    }
}
