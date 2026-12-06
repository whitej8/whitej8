package com.dosed

import com.dosed.vision.CardScale
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Finding the card, and refusing to find one that is not there.
 *
 * Synthetic rectangles, because what is being tested is the decision and not the photography: a
 * card-shaped rectangle gives a scale, and anything else gives nothing. The refusals matter more
 * than the acceptance. A wrong scale is a check that passes a pill of the wrong size, so the
 * shapes that are nearly a card have to be rejected.
 */
class CardScaleTest {

    private val width = 400
    private val height = 300
    private val surface = 0xFF1E1E1E.toInt()
    private val card = 0xFFF2F2F2.toInt()

    /** A pale rectangle on a dark surface, placed at the top left. */
    private fun frame(boxWidth: Int, boxHeight: Int, colour: Int = card): LabImage {
        val argb = IntArray(width * height) { surface }
        for (y in 20 until (20 + boxHeight).coerceAtMost(height)) {
            for (x in 20 until (20 + boxWidth).coerceAtMost(width)) {
                argb[y * width + x] = colour
            }
        }
        return LabImage(Pixels(width, height, argb))
    }

    /** A card at this many pixels on its long edge, at the real 85.60 by 53.98 ratio. */
    private fun cardOf(longSide: Int): LabImage =
        frame(longSide, Math.round(longSide * (CardScale.CARD_SHORT_MM / CardScale.CARD_LONG_MM)).toInt())

    @Test
    fun `a card gives millimetres per pixel`() {
        val scale = CardScale.find(cardOf(214))

        assertNotNull(scale)
        assertEquals(214, scale!!.longSidePx)
        // 85.60 mm over 214 px is 0.4 mm per pixel, so a 10 mm pill is 25 px across.
        assertEquals(0.4, scale.mmPerPixel, 0.005)
    }

    @Test
    fun `a bigger card in the frame means a finer scale`() {
        val near = CardScale.find(cardOf(300))!!
        val far = CardScale.find(cardOf(150))!!

        assertEquals(2.0, far.mmPerPixel / near.mmPerPixel, 0.02)
    }

    @Test
    fun `a square is not a card`() {
        assertNull(CardScale.find(frame(200, 200)))
    }

    @Test
    fun `a phone is not a card`() {
        // Much longer than it is wide: about 0.46 rather than 0.63.
        assertNull(CardScale.find(frame(260, 120)))
    }

    @Test
    fun `nothing on the surface at all gives no scale`() {
        val argb = IntArray(width * height) { surface }
        assertNull(CardScale.find(LabImage(Pixels(width, height, argb))))
    }

    @Test
    fun `a card too small to measure from is refused`() {
        // Under the minimum area fraction: too far away for its edges to be worth trusting.
        assertNull(CardScale.find(cardOf(60)))
    }
}
