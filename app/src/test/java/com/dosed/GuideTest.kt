package com.dosed

import com.dosed.vision.Guide
import com.dosed.vision.Lab
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.SizeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The guide the camera draws, and the scale it is worth.
 *
 * Everything downstream of the camera now takes its millimetres from these boxes rather than
 * from a search through the photograph, so an error in here is an error in every size the app
 * records. That is what this file is for: the numbers, and the gate that decides the card is
 * really in its box.
 */
class GuideTest {

    private val width = 480
    private val height = 640
    private val layout = Guide.layout(width, height)
    private val mmPerPixel = Guide.mmPerPixel(width)

    @Test
    fun `the card box is the shape of a card`() {
        val shape = layout.card.height.toDouble() / layout.card.width
        assertTrue(
            "card box is ${layout.card.width} x ${layout.card.height}, shape $shape",
            abs(shape - Guide.CARD_SHAPE) < 0.01,
        )
    }

    @Test
    fun `filling the card box means the frame is a known width`() {
        val across = layout.card.width * mmPerPixel
        assertTrue(
            "the card box measures $across mm, and a card is 85.60",
            abs(across - SizeReference.CARD.millimetres) < 0.5,
        )
        val down = layout.card.height * mmPerPixel
        assertTrue("the card box measures $down mm down, and a card is 53.98", abs(down - 53.98) < 0.6)
    }

    @Test
    fun `a medication box holds two capsules and not an inhaler`() {
        val across = layout.faceUp.width * mmPerPixel
        assertTrue("a medication box is $across mm", across in 40.0..44.0)
        // Two 26 mm capsules fit. A 90 mm inhaler cannot, which is the whole point of the size.
        assertTrue(across > 26.0 * 1.5)
        assertTrue(across < 90.0)
    }

    @Test
    fun `the two halves meet without overlapping and cover the whole box`() {
        // One box with a line down it, so the halves share a border. No pixel may be in both,
        // or a pill on the line would be two pills.
        assertEquals(layout.faceUp.right + 1, layout.faceDown.left)
        assertEquals(layout.faceUp.top, layout.faceDown.top)
        assertEquals(layout.faceUp.bottom, layout.faceDown.bottom)
        assertEquals(layout.faceUp.width + layout.faceDown.width, layout.medication.width)
    }

    @Test
    fun `no box touches the card or leaves the frame`() {
        assertTrue("the faces overlap the card", layout.medication.bottom < layout.card.top)
        for (box in listOf(layout.card, layout.faceUp, layout.faceDown)) {
            assertTrue("$box leaves the frame", box.left >= 0 && box.top >= 0)
            assertTrue("$box leaves the frame", box.right < width && box.bottom < height)
        }
    }

    // ----------------------------------------------------------------- the gate

    /** A frame of one tone, with one brighter rectangle on it. */
    private fun frame(card: Guide.Box?, surface: Int = 40, paper: Int = 200): (Int, Int) -> Double =
        { x, y ->
            when {
                x < 0 || y < 0 || x >= width || y >= height -> -1.0
                card != null && card.contains(x, y) -> paper.toDouble()
                else -> surface.toDouble()
            }
        }

    private fun check(card: Guide.Box?) =
        Guide.Fit.check(layout.card, width, height, frame(card))

    @Test
    fun `a card on the box fills it`() {
        assertEquals(Guide.Fit.Verdict.FILLED, check(layout.card))
    }

    @Test
    fun `a card inside the box is too far away`() {
        assertEquals(Guide.Fit.Verdict.TOO_SMALL, check(layout.card.inset(0.05)))
    }

    @Test
    fun `a card over the box is too close`() {
        assertEquals(Guide.Fit.Verdict.TOO_BIG, check(layout.card.inset(-0.05)))
    }

    @Test
    fun `an empty surface is not a card`() {
        assertEquals(Guide.Fit.Verdict.NOT_FOUND, check(null))
    }

    @Test
    fun `a textured surface with no card on it is not a card`() {
        // The shutter fired on an empty table (user, 2026-12-09). Texture gives a strong step
        // somewhere near every border, and the medians of those steps sit at zero, which is
        // what a perfectly filled box looks like. Here the steps are bigger than a real card's
        // and the answer still has to be no, because they do not agree with one another.
        val noisy = { x: Int, y: Int ->
            if (x < 0 || y < 0 || x >= width || y >= height) -1.0
            else (100 + (x * 7919 + y * 104729) % 97).toDouble()
        }
        assertEquals(
            Guide.Fit.Verdict.NOT_FOUND,
            Guide.Fit.check(layout.card, width, height, noisy),
        )
    }

    @Test
    fun `a card on a textured surface is still a card`() {
        // The tightening may not cost the real case: a card on a grainy table still has four
        // straight edges, and grain either side of them does not take that away.
        val grainy = { x: Int, y: Int ->
            when {
                x < 0 || y < 0 || x >= width || y >= height -> -1.0
                layout.card.contains(x, y) -> 210.0
                else -> (30 + (x * 7919 + y * 104729) % 25).toDouble()
            }
        }
        assertEquals(
            Guide.Fit.Verdict.FILLED,
            Guide.Fit.check(layout.card, width, height, grainy),
        )
    }

    @Test
    fun `a card the same tone as the table is not a card`() {
        // The one failure the gate cannot see through, and it has to report it rather than
        // guess: a white card on a white counter has no edge to find.
        val blended = Guide.Fit.check(layout.card, width, height, frame(layout.card, paper = 44))
        assertEquals(Guide.Fit.Verdict.NOT_FOUND, blended)
    }

    @Test
    fun `a few pixels of slop still counts as filled`() {
        // A person holding a phone is not going to land on the pixel, and a gate that demands it
        // is a gate that never fires (user, 2026-12-05).
        val nudged = Guide.Box(
            left = layout.card.left + 3,
            top = layout.card.top - 2,
            right = layout.card.right + 2,
            bottom = layout.card.bottom + 3,
        )
        assertEquals(Guide.Fit.Verdict.FILLED, check(nudged))
    }

    // ----------------------------------------------------------------- the medicines

    private fun image(blobs: List<Guide.Box>, surface: Int = 0x33302C, pill: Int = 0xF2EFE7): LabImage {
        val argb = IntArray(width * height) { 0xFF000000.toInt() or surface }
        for (blob in blobs) {
            for (y in blob.top..blob.bottom) {
                for (x in blob.left..blob.right) {
                    argb[y * width + x] = 0xFF000000.toInt() or pill
                }
            }
        }
        return LabImage(Pixels(width, height, argb))
    }

    private fun tablet(box: Guide.Box): Guide.Box {
        // About 20 mm across, in the middle of the box it is given.
        val half = (10.0 / mmPerPixel).toInt()
        return Guide.Box(
            left = box.centreX - half,
            top = box.centreY - half / 2,
            right = box.centreX + half,
            bottom = box.centreY + half / 2,
        )
    }

    @Test
    fun `a tablet in its box is found and measures what it is`() {
        val lab = image(listOf(tablet(layout.faceUp)))
        val surface = Guide.surfaceOf(lab, layout)
        val found = Guide.medicinesIn(lab, layout.faceUp, surface)

        assertEquals(1, found.size)
        val across = found.single().longSide * mmPerPixel
        assertTrue("found $across mm across, laid out as 20", abs(across - 20.0) < 1.5)
    }

    @Test
    fun `nothing outside the boxes is a medicine`() {
        // The card itself, a sleeve, the edge of the table. None of it is in a box, so none of
        // it is ever looked at.
        val lab = image(listOf(layout.card, tablet(layout.faceUp)))
        val surface = Guide.surfaceOf(lab, layout)

        assertEquals(1, Guide.medicinesIn(lab, layout.faceUp, surface).size)
        assertEquals(0, Guide.medicinesIn(lab, layout.faceDown, surface).size)
    }

    @Test
    fun `both boxes filled is both faces`() {
        val lab = image(listOf(tablet(layout.faceUp), tablet(layout.faceDown)))
        val surface = Guide.surfaceOf(lab, layout)

        assertEquals(1, Guide.medicinesIn(lab, layout.faceUp, surface).size)
        assertEquals(1, Guide.medicinesIn(lab, layout.faceDown, surface).size)
    }

    @Test
    fun `the surface is sampled from round the card and not from the pills`() {
        val lab = image(listOf(tablet(layout.faceUp), tablet(layout.faceDown)))
        val surface = Guide.surfaceOf(lab, layout)
        val table = Lab.ofRgb(0x33, 0x30, 0x2C)

        assertTrue(
            "sampled $surface, the table is $table",
            surface.distanceTo(table) < 1.0,
        )
    }

    @Test
    fun `a busy surface is reported rather than measured`() {
        // Half the box unlike the surface is not a pill on a table, it is a patterned table,
        // and there is nothing in it worth measuring.
        val busy = Guide.Box(
            left = layout.faceUp.left,
            top = layout.faceUp.top,
            right = layout.faceUp.right,
            bottom = layout.faceUp.centreY,
        )
        val lab = image(listOf(busy))
        val surface = Guide.surfaceOf(lab, layout)

        assertEquals(0, Guide.medicinesIn(lab, layout.faceUp, surface).size)
    }
}
