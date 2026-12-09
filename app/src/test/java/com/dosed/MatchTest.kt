package com.dosed

import com.dosed.vision.Descriptor
import com.dosed.vision.Distance
import com.dosed.vision.Match
import com.dosed.vision.Shape
import com.dosed.vision.SizeCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shape, then size, then colour, on the dose that forced the order (user, 2026-12-07).
 *
 * Three tablets were photographed on a wooden table: a big white oval, a white caplet and a
 * small yellow round one. Each had been photographed beforehand next to a nickel, which is where
 * the millimetres below come from. Every number in this file was measured off those photographs,
 * so a change that breaks this test breaks a case that actually happened.
 *
 * The colours here are deliberately wrong in the way the real ones were wrong: both white
 * tablets photograph nearest the caplet's reference, so colour alone names them after each
 * other. Size is what tells them apart, and size now runs first.
 */
class MatchTest {

    // Three colours, as histograms with all their weight in one bin: white-as-the-oval-was-
    // photographed, white-as-the-caplet-was-photographed, and yellow.
    private fun colour(bin: Int) = DoubleArray(Descriptor.BINS * Descriptor.BINS * Descriptor.BINS)
        .also { it[bin] = 1.0 }

    private val whiteOne = colour(10)
    private val whiteTwo = colour(20)
    private val yellow = colour(30)

    private fun descriptor(colour: DoubleArray, aspect: Double, circularity: Double = 0.80) =
        Descriptor(colour = colour, aspect = aspect, circularity = circularity, sizeRatio = 1.0)

    // The references, measured against the nickel.
    private val oval = Match.Candidate(
        medicineId = 1,
        name = "big white oval",
        faces = listOf(descriptor(whiteOne, aspect = 11.9 / 24.4)),
        size = SizeCheck.Known(lengthMm = 24.4, widthMm = 11.9),
    )
    private val caplet = Match.Candidate(
        medicineId = 2,
        name = "white caplet",
        faces = listOf(descriptor(whiteTwo, aspect = 10.1 / 22.8)),
        size = SizeCheck.Known(lengthMm = 22.8, widthMm = 10.1),
    )
    private val round = Match.Candidate(
        medicineId = 3,
        name = "small yellow round",
        faces = listOf(descriptor(yellow, aspect = 1.0, circularity = 0.95)),
        size = SizeCheck.Known(lengthMm = 8.5, widthMm = 8.5),
    )

    // The dose photograph, 20:24:17. No coin in the frame.
    private val seenOval = Match.Seen(
        longSidePx = 233.0,
        shortSidePx = 110.0,
        descriptor = descriptor(whiteTwo, aspect = 110.0 / 233.0),
    )
    private val seenCaplet = Match.Seen(
        longSidePx = 213.0,
        shortSidePx = 98.0,
        descriptor = descriptor(whiteTwo, aspect = 98.0 / 213.0),
    )
    private val seenRound = Match.Seen(
        longSidePx = 85.0,
        shortSidePx = 82.0,
        descriptor = descriptor(yellow, aspect = 82.0 / 85.0, circularity = 0.95),
    )

    private val dose = listOf(seenOval, seenCaplet, seenRound)
    private val enrolled = listOf(oval, caplet, round)

    @Test
    fun `colour on its own names the two white tablets after each other`() {
        // The state of affairs this reorder exists for. Nothing is asserted about Match here:
        // this is the old behaviour, kept as a test so that fixing the colours in some later
        // build does not quietly make the rest of this file prove nothing.
        val toOval = Distance.between(seenOval.descriptor, oval.faces.single())
        val toCaplet = Distance.between(seenOval.descriptor, caplet.faces.single())

        assertTrue(
            "colour should still prefer the wrong reference here: $toOval vs $toCaplet",
            toCaplet < toOval,
        )
    }

    @Test
    fun `size names all three correctly with no ruler in the frame`() {
        val results = Match.run(dose, enrolled)

        assertEquals(listOf("big white oval", "white caplet", "small yellow round"),
            results.map { it.candidate?.name })
    }

    @Test
    fun `the two white tablets are settled by size and not by colour`() {
        val results = Match.run(dose, enrolled)

        assertEquals(Match.Decided.SIZE, results[0].decidedBy)
        assertEquals(Match.Decided.SIZE, results[1].decidedBy)
    }

    @Test
    fun `shape strikes the round tablet out before anything is measured`() {
        val results = Match.run(dose, enrolled)

        // Two of three medicines survive for each white tablet, one for the round one.
        assertEquals(1, results[0].ruledOutByShape)
        assertEquals(1, results[1].ruledOutByShape)
        assertEquals(2, results[2].ruledOutByShape)
    }

    @Test
    fun `holding two of the bigger tablet is not read as one of each`() {
        // The error that matters: the oval taken twice, the caplet skipped. Nothing may report
        // that as a correct dose.
        val results = Match.run(listOf(seenOval, seenOval, seenRound), enrolled)

        assertTrue(
            results.map { it.candidate?.name }.toString(),
            results.count { it.candidate?.name == "white caplet" } == 0,
        )
    }

    @Test
    fun `a medicine never photographed with a ruler still matches on colour`() {
        val unmeasured = caplet.copy(size = null)
        val results = Match.run(listOf(seenCaplet), listOf(unmeasured))

        assertEquals("white caplet", results.single().candidate?.name)
        assertEquals(Match.Decided.COLOUR, results.single().decidedBy)
        assertNull(results.single().sizeError)
    }

    @Test
    fun `one pill alone cannot infer a scale, but a coin in the frame gives one`() {
        val alone = Match.run(listOf(seenOval), enrolled)
        assertEquals(Match.Decided.COLOUR, alone.single().decidedBy)

        // With the coin measured, 233 px of oval is 24.4 mm and size decides on its own.
        val withCoin = Match.run(listOf(seenOval), enrolled, scale = 24.4 / 233.0)
        assertEquals(Match.Decided.SIZE, withCoin.single().decidedBy)
        assertEquals("big white oval", withCoin.single().candidate?.name)
    }

    @Test
    fun `a pill of no known shape matches nothing rather than matching the nearest`() {
        val foreign = Match.Seen(
            longSidePx = 120.0,
            shortSidePx = 30.0,
            descriptor = descriptor(whiteTwo, aspect = 0.25),
        )
        val results = Match.run(listOf(foreign, seenRound), enrolled)

        assertNull(results[0].candidate)
        assertEquals(Match.Decided.NOTHING, results[0].decidedBy)
        assertNotNull(results[1].candidate)
    }

    @Test
    fun `the shape gate is wide enough for a tablet lying at an angle`() {
        assertTrue(Shape.compatible(110.0 / 233.0, 11.9 / 24.4))
        assertTrue(Shape.compatible(98.0 / 213.0, 10.1 / 22.8))
        // A round tablet and a caplet are never the same shape.
        assertTrue(!Shape.compatible(1.0, 10.1 / 22.8))
        assertEquals(Shape.Kind.ROUND, Shape.kindOf(0.96))
        assertEquals(Shape.Kind.OBLONG, Shape.kindOf(0.47))
    }
}
