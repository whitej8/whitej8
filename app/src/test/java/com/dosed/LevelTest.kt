package com.dosed

import com.dosed.vision.Level
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gravity sensor reports the direction of the sky in the phone's own axes, so lying flat with
 * the screen up is (0, 0, +9.81) and the rear camera is pointing straight down.
 */
class LevelTest {

    @Test
    fun `lying flat is level and the bubble is in the middle`() {
        val reading = Level.read(0.0, 0.0, 9.81)!!
        assertEquals(0.0, reading.degrees, 0.001)
        assertEquals(0.0, reading.x, 0.001)
        assertEquals(0.0, reading.y, 0.001)
        assertTrue(reading.level)
    }

    @Test
    fun `stood on edge is ninety degrees off`() {
        val reading = Level.read(0.0, 9.81, 0.0)!!
        assertEquals(90.0, reading.degrees, 0.001)
        assertTrue(!reading.level)
    }

    @Test
    fun `just inside ten degrees is level enough and just outside is not`() {
        // Either side of the boundary, not on it: building the vector from an angle and reading
        // it back lands a rounding error away from exactly ten.
        assertTrue(atDegrees(9.9).level)
        assertTrue(!atDegrees(10.1).level)
    }

    @Test
    fun `the bubble floats to the high side`() {
        // The sky leaning to -x means the right edge is down, so the left edge is the high one
        // and that is where the bubble goes.
        val rightEdgeDown = Level.read(-5.0, 0.0, 8.4)!!
        assertTrue("bubble should sit left, was ${rightEdgeDown.x}", rightEdgeDown.x < 0.0)
        assertEquals(0.0, rightEdgeDown.y, 0.001)
    }

    @Test
    fun `the top edge down puts the bubble at the bottom of the screen`() {
        // The phone's y runs up the screen and the screen's runs down, so this sign is the one
        // most easily got backwards.
        val topEdgeDown = Level.read(0.0, -5.0, 8.4)!!
        assertTrue("bubble should sit low, was ${topEdgeDown.y}", topEdgeDown.y > 0.0)
        assertEquals(0.0, topEdgeDown.x, 0.001)
    }

    @Test
    fun `the bubble reaches the rim and stops there`() {
        val atRim = atDegrees(Level.RIM_DEGREES, towardsX = true)
        val wayPast = atDegrees(70.0, towardsX = true)
        assertEquals(1.0, abs(atRim.x), 0.001)
        assertEquals(1.0, abs(wayPast.x), 0.001)
    }

    @Test
    fun `how far the bubble has gone is proportional to the tilt`() {
        val half = atDegrees(Level.RIM_DEGREES / 2, towardsX = true)
        assertEquals(0.5, abs(half.x), 0.01)
    }

    @Test
    fun `free fall has no direction and reports nothing`() {
        assertNull(Level.read(0.0, 0.0, 0.0))
    }

    @Test
    fun `an upside down phone is not mistaken for a level one`() {
        // Screen down, camera pointing at the ceiling. Nothing to photograph, and 180 degrees
        // off flat, which must not come back as a small angle.
        val reading = Level.read(0.0, 0.0, -9.81)!!
        assertEquals(180.0, reading.degrees, 0.001)
        assertTrue(!reading.level)
    }

    private fun atDegrees(degrees: Double, towardsX: Boolean = true): Level.Reading {
        val radians = Math.toRadians(degrees)
        val sideways = 9.81 * kotlin.math.sin(radians)
        val up = 9.81 * kotlin.math.cos(radians)
        return if (towardsX) Level.read(sideways, 0.0, up)!! else Level.read(0.0, sideways, up)!!
    }
}
