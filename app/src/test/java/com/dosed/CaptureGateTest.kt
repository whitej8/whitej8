package com.dosed

import com.dosed.vision.CaptureGate
import com.dosed.vision.CardScale
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.SizeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the camera waits for before it takes the picture.
 *
 * The refusals are the point. Both cameras fired on stillness alone, and a phone lying on a table
 * is still, so the walkthrough photographed the carpet (user, 2026-12-04). An empty frame has to
 * come back as something to wait for, every time, or the picture that reaches the check is of
 * nothing and the person is told their pills are wrong.
 *
 * Synthetic shapes on a dark surface, like [CardScaleTest]: what is under test is the decision.
 */
class CaptureGateTest {

    private val width = 400
    private val height = 300
    private val surface = 0xFF1E1E1E.toInt()
    private val pale = 0xFFF2F2F2.toInt()

    private class Frame(val width: Int, val height: Int, background: Int) {
        val argb = IntArray(width * height) { background }

        fun box(left: Int, top: Int, boxWidth: Int, boxHeight: Int, colour: Int) {
            for (y in top until (top + boxHeight).coerceAtMost(height)) {
                for (x in left until (left + boxWidth).coerceAtMost(width)) {
                    argb[y * width + x] = colour
                }
            }
        }

        /** A pill: an ellipse, so its bounding box is not filled the way a card's is. */
        fun pill(centreX: Int, centreY: Int, radiusX: Int, radiusY: Int, colour: Int) {
            for (y in (centreY - radiusY)..(centreY + radiusY)) {
                for (x in (centreX - radiusX)..(centreX + radiusX)) {
                    if (x < 0 || y < 0 || x >= width || y >= height) continue
                    val dx = (x - centreX).toDouble() / radiusX
                    val dy = (y - centreY).toDouble() / radiusY
                    if (dx * dx + dy * dy <= 1.0) argb[y * width + x] = colour
                }
            }
        }

        fun lab(): LabImage = LabImage(Pixels(width, height, argb))
    }

    private fun frame(): Frame = Frame(width, height, surface)

    /** 214 px on the long edge, at the real card ratio: 0.4 mm per pixel. */
    private fun Frame.card() = box(20, 20, 214, 135, pale)

    private fun Frame.tablet() = pill(320, 240, 22, 16, pale)

    @Test
    fun `an empty frame is never photographed`() {
        assertTrue(CaptureGate.forDose(frame().lab()) is CaptureGate.Verdict.Wait)
        assertTrue(CaptureGate.forReference(frame().lab()) is CaptureGate.Verdict.Wait)
    }

    @Test
    fun `pills in the frame are enough for a dose check`() {
        val it = frame()
        it.tablet()

        assertEquals(CaptureGate.Verdict.Ready, CaptureGate.forDose(it.lab()))
    }

    @Test
    fun `a reference waits for the card`() {
        val it = frame()
        it.tablet()

        val verdict = CaptureGate.forReference(it.lab())

        assertTrue(verdict is CaptureGate.Verdict.Wait)
        // Named from the first frame, because the person said what they were using on the screen
        // before the camera: "Scanning for card", not "Scanning for size reference".
        assertEquals(
            CaptureGate.Verdict.Wait(
                CaptureGate.scanningFor(SizeReference.CARD),
                CaptureGate.ONE_SIDE,
            ),
            verdict,
        )
    }

    @Test
    fun `a card on its own is not a pill to photograph`() {
        val it = frame()
        it.card()

        val verdict = CaptureGate.forReference(it.lab())

        assertTrue(verdict is CaptureGate.Verdict.Wait)
        assertEquals(
            CaptureGate.Verdict.Wait(
                CaptureGate.found(SizeReference.CARD),
                CaptureGate.SCANNING_FOR_PILLS,
            ),
            verdict,
        )
    }

    @Test
    fun `a pill beside a card is what it is waiting for`() {
        val it = frame()
        it.card()
        it.tablet()

        assertEquals(CaptureGate.Verdict.Ready, CaptureGate.forReference(it.lab()))
    }

    /**
     * The one that was silently wrong before this existed.
     *
     * The card is pale, solid and larger than any pill, so "the largest region" picked the card.
     * That region is what a reference photograph is described from and what the dose check counts,
     * so the enrolled descriptor would have been of a bank card.
     */
    @Test
    fun `the largest pill region is the pill and not the card`() {
        val it = frame()
        it.card()
        it.tablet()
        val lab = it.lab()

        val everything = com.dosed.vision.Segmenter.regions(lab)
        val pills = CaptureGate.pillRegions(lab)

        // The card really is in there, and really is the biggest thing.
        assertEquals(214, everything.maxOf { region -> region.longSide })
        assertTrue(everything.any { region -> CardScale.looksLikeACard(region) })
        // And it is not one of the pills.
        // 22 px of radius either side of the centre pixel.
        assertEquals(45, pills.maxOf { region -> region.longSide })
    }
}
