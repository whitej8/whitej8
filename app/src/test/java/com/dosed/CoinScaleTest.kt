package com.dosed

import com.dosed.vision.CaptureGate
import com.dosed.vision.CoinScale
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.SizeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * A coin as the ruler, which is harder than a card for one reason: a coin is the same shape as a
 * tablet.
 *
 * So the tests that matter are the ones where both are in the frame. Synthetic shapes, like the
 * rest of the suite: what is under test is the decision, not the photograph.
 */
class CoinScaleTest {

    private val width = 400
    private val height = 300

    private class Frame(val width: Int, val height: Int, background: Int) {
        val argb = IntArray(width * height) { background }

        fun disc(cx: Int, cy: Int, radius: Int, colour: Int) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    if (hypot((x - cx).toDouble(), (y - cy).toDouble()) <= radius) {
                        argb[y * width + x] = colour
                    }
                }
            }
        }

        fun rectangle(left: Int, top: Int, boxWidth: Int, boxHeight: Int, colour: Int) {
            for (y in top until (top + boxHeight).coerceAtMost(height)) {
                for (x in left until (left + boxWidth).coerceAtMost(width)) {
                    argb[y * width + x] = colour
                }
            }
        }

        fun lab(): LabImage = LabImage(Pixels(width, height, argb))
    }

    private val counter = 0xFF1B1B1B.toInt()
    private val metal = 0xFF8A8D8F.toInt()
    private val tablet = 0xFFF2F0EA.toInt()

    /** A circulated cent: warm, middling dark, and nothing like the grey of every other coin. */
    private val copper = 0xFF9A6244.toInt()

    private fun frame(): Frame = Frame(width, height, counter)

    /** A quarter beside a tablet: the coin is the grey one, whatever the sizes turn out to be. */
    private fun quarterAndTablet(): Frame {
        val frame = frame()
        frame.disc(cx = 120, cy = 150, radius = 30, colour = metal)
        frame.disc(cx = 300, cy = 150, radius = 16, colour = tablet)
        return frame
    }

    @Test
    fun `a coin is found and measured`() {
        val scale = CoinScale.find(quarterAndTablet().lab(), SizeReference.QUARTER.millimetres)

        assertNotNull(scale)
        // 24.26 mm across about 60 px.
        assertTrue(scale.toString(), scale!!.mmPerPixel > 0.37 && scale.mmPerPixel < 0.44)
    }

    /** The whole risk in one test: a white tablet is not a coin, however round it is. */
    @Test
    fun `a tablet on its own is not a coin`() {
        val frame = frame()
        frame.disc(cx = 200, cy = 150, radius = 30, colour = tablet)

        assertNull(CoinScale.find(frame.lab(), SizeReference.QUARTER.millimetres))
    }

    /** Nor is a card, which is the right shape for a different ruler. */
    @Test
    fun `a card is not a coin`() {
        val frame = frame()
        frame.rectangle(60, 60, 214, 135, metal)

        assertNull(CoinScale.find(frame.lab(), SizeReference.QUARTER.millimetres))
    }

    @Test
    fun `the coin is not counted as a pill`() {
        val pills = CaptureGate.pillRegions(quarterAndTablet().lab(), SizeReference.QUARTER)

        assertEquals(1, pills.size)
        // The tablet, not the coin: 32 px across rather than 60.
        assertTrue(pills.first().longSide < 40)
    }

    @Test
    fun `the gate waits for the coin it was told about`() {
        val frame = frame()
        frame.disc(cx = 300, cy = 150, radius = 16, colour = tablet)

        val verdict = CaptureGate.forReference(frame.lab(), SizeReference.QUARTER)

        assertEquals(
            // The reference is still missing; the one tablet is already found.
            CaptureGate.Verdict.Wait(
                CaptureGate.scanningFor(SizeReference.QUARTER),
                CaptureGate.ONE_SIDE,
            ),
            verdict,
        )
    }

    @Test
    fun `a pill and a coin together are ready`() {
        assertEquals(
            CaptureGate.Verdict.Ready,
            CaptureGate.forReference(quarterAndTablet().lab(), SizeReference.QUARTER),
        )
    }

    /** The same frame with the card chosen: there is no card in it, so there is no measurement. */
    @Test
    fun `a coin does not pass for a card`() {
        val verdict = CaptureGate.forReference(quarterAndTablet().lab(), SizeReference.CARD)

        assertTrue(
            verdict.toString(),
            (verdict as CaptureGate.Verdict.Wait).say.startsWith(
                CaptureGate.scanningFor(SizeReference.CARD),
            ),
        )
    }

    /**
     * The penny, which needed the colour test to take the choice as well as the size.
     *
     * A cent is copper-plated zinc, so the grey band that finds a quarter would never find it.
     */
    @Test
    fun `a penny is found and measured`() {
        val frame = frame()
        frame.disc(cx = 120, cy = 150, radius = 30, colour = copper)
        frame.disc(cx = 300, cy = 150, radius = 16, colour = tablet)

        val scale = CoinScale.find(
            frame.lab(),
            SizeReference.PENNY.millimetres,
            copper = SizeReference.PENNY.copper,
        )

        assertNotNull(scale)
        // 19.05 mm across about 60 px.
        assertTrue(scale.toString(), scale!!.mmPerPixel > 0.29 && scale.mmPerPixel < 0.35)
    }

    /** And it is only looked for when it was named: a penny is not a quarter. */
    @Test
    fun `a penny is not taken for a grey coin`() {
        val frame = frame()
        frame.disc(cx = 120, cy = 150, radius = 30, colour = copper)

        assertNull(CoinScale.find(frame.lab(), SizeReference.QUARTER.millimetres))
    }

    /** Nor the other way about, which is what keeps the two scales apart. */
    @Test
    fun `a grey coin is not taken for a penny`() {
        val frame = frame()
        frame.disc(cx = 120, cy = 150, radius = 30, colour = metal)

        assertNull(
            CoinScale.find(frame.lab(), SizeReference.PENNY.millimetres, copper = true),
        )
    }

    /** A white tablet is not a penny either, however round it is. */
    @Test
    fun `a tablet is not a penny`() {
        val frame = frame()
        frame.disc(cx = 200, cy = 150, radius = 30, colour = tablet)

        assertNull(
            CoinScale.find(frame.lab(), SizeReference.PENNY.millimetres, copper = true),
        )
    }

    /** The gate measures a penny too, and does not count it as one of the pills. */
    @Test
    fun `a pill and a penny together are ready`() {
        val frame = frame()
        frame.disc(cx = 120, cy = 150, radius = 30, colour = copper)
        frame.disc(cx = 300, cy = 150, radius = 16, colour = tablet)

        assertEquals(
            CaptureGate.Verdict.Ready,
            CaptureGate.forReference(frame.lab(), SizeReference.PENNY),
        )
        assertEquals(1, CaptureGate.pillRegions(frame.lab(), SizeReference.PENNY).size)
    }

    /** Every choice reads one way in a sentence and another on its chip. */
    @Test
    fun `every reference has a chip label and a sentence label`() {
        SizeReference.entries.forEach {
            assertTrue(it.name, it.label.isNotBlank() && it.choice.isNotBlank())
            assertEquals(it.name, it.label, it.label.lowercase())
        }
        assertEquals("Magnetic Stripe Card (or similar)", SizeReference.CARD.choice)
        assertEquals("Penny", SizeReference.PENNY.choice)
    }

    @Test
    fun `every coin on the list has its own size`() {
        val sizes = SizeReference.entries.map { it.millimetres }

        assertEquals(sizes.size, sizes.distinct().size)
    }
}
