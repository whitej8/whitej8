package com.dosed

import com.dosed.vision.Guide
import com.dosed.vision.Upright
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Turning a photograph the right way up, and finding an upright rectangle in the stored pixels.
 *
 * The camera's gate found the card in its box and fired; the measuring then read the same
 * photograph as a landscape frame, laid the portrait guide over it, and said the card was not
 * there, over and over, while the person looked at it lying in the box (moto G, 2026-12-09).
 */
class UprightTest {

    // The phone's own numbers: it stores the sensor's landscape buffer and writes 6 beside it.
    private val rawWidth = 4096
    private val rawHeight = 3072

    @Test
    fun `orientation 6 is a quarter turn clockwise`() {
        assertEquals(90, Upright.degreesFor(Upright.ROTATE_90))
        assertEquals(180, Upright.degreesFor(Upright.ROTATE_180))
        assertEquals(270, Upright.degreesFor(Upright.ROTATE_270))
    }

    @Test
    fun `no tag, and anything mirrored, is left alone`() {
        assertEquals(0, Upright.degreesFor(Upright.NORMAL))
        assertEquals(0, Upright.degreesFor(0))
        assertEquals(0, Upright.degreesFor(2))
    }

    @Test
    fun `a quarter turn makes the landscape photo portrait`() {
        assertEquals(3072 to 4096, Upright.sizeOf(rawWidth, rawHeight, 90))
        assertEquals(4096 to 3072, Upright.sizeOf(rawWidth, rawHeight, 0))
        assertEquals(4096 to 3072, Upright.sizeOf(rawWidth, rawHeight, 180))
    }

    @Test
    fun `an upright box maps into the stored pixels and keeps its size`() {
        // The card box of a portrait 3072 x 4096 frame, roughly where the guide puts it.
        val card = Guide.Box(left = 460, top = 2600, right = 2611, bottom = 3957)
        val stored = Upright.rawBox(card, rawWidth, rawHeight, 90)
        // Across and down swap over: a box wider than it is tall becomes taller than it is wide.
        assertEquals(card.height, stored.width)
        assertEquals(card.width, stored.height)
        assertTrue(stored)
    }

    @Test
    fun `the top left of an upright photo is the bottom left of the stored one`() {
        // One pixel, so there is nothing to argue about. Turning the stored pixels 90 clockwise
        // puts the stored bottom-left corner at the top left.
        val corner = Guide.Box(0, 0, 0, 0)
        val stored = Upright.rawBox(corner, rawWidth, rawHeight, 90)
        assertEquals(0, stored.left)
        assertEquals(rawHeight - 1, stored.top)
    }

    @Test
    fun `a half turn is its own opposite`() {
        val box = Guide.Box(left = 100, top = 200, right = 400, bottom = 900)
        val once = Upright.rawBox(box, rawWidth, rawHeight, 180)
        val back = Upright.rawBox(once, rawWidth, rawHeight, 180)
        assertEquals(box, back)
    }

    @Test
    fun `three quarter turns put it back where a quarter turn found it`() {
        val box = Guide.Box(left = 100, top = 200, right = 400, bottom = 900)
        val stored = Upright.rawBox(box, rawWidth, rawHeight, 270)
        assertEquals(box.height, stored.width)
        assertEquals(box.width, stored.height)
        assertTrue(stored)
    }

    @Test
    fun `no turn changes nothing`() {
        val box = Guide.Box(left = 100, top = 200, right = 400, bottom = 900)
        assertEquals(box, Upright.rawBox(box, rawWidth, rawHeight, 0))
    }

    /** Every box handed to a region decoder has to be inside the picture, or it throws. */
    private fun assertTrue(stored: Guide.Box) {
        org.junit.Assert.assertTrue(
            "$stored leaves the stored picture",
            stored.left >= 0 && stored.top >= 0 &&
                stored.right < rawWidth && stored.bottom < rawHeight,
        )
    }
}
