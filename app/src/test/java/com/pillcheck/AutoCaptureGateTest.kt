package com.pillcheck

import com.pillcheck.vision.AutoCaptureGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Auto-capture is what makes a normal dose one tap, so the timing rules get tested rather than
 * eyeballed on a phone.
 */
class AutoCaptureGateTest {

    private val width = AutoCaptureGate.ANALYSIS_WIDTH
    private val height = AutoCaptureGate.ANALYSIS_HEIGHT

    /** A textured scene with something clearly brighter than the surface. */
    private fun frame(withPills: Boolean, seed: Int = 1, shift: Float = 0f): FloatArray {
        val random = Random(seed)
        return FloatArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val inPill = withPills && x in 60..90 && y in 40..70
            if (inPill) 240f else (110f + shift + random.nextInt(30))
        }
    }

    private fun offer(gate: AutoCaptureGate, luma: FloatArray, atMillis: Long) =
        gate.offer(luma, width, height, atMillis)

    @Test
    fun `it waits until the frame has been steady for about a second`() {
        val gate = AutoCaptureGate()
        val still = frame(withPills = true)
        // First frame has no predecessor, so motion is unknown and it cannot fire.
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, still.copyOf(), 0))
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, still.copyOf(), 100))
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, still.copyOf(), 900))
        assertEquals(AutoCaptureGate.Decision.CAPTURE, offer(gate, still.copyOf(), 1_200))
    }

    @Test
    fun `it fires only once per arming`() {
        val gate = AutoCaptureGate()
        val still = frame(withPills = true)
        // The first frame has no predecessor, so the steady timer can only start on the second.
        offer(gate, still.copyOf(), 0)
        offer(gate, still.copyOf(), 200)
        assertEquals(AutoCaptureGate.Decision.CAPTURE, offer(gate, still.copyOf(), 1_500))
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, still.copyOf(), 3_000))
    }

    @Test
    fun `a moving phone resets the steady timer`() {
        val gate = AutoCaptureGate()
        offer(gate, frame(withPills = true, seed = 1), 0)
        offer(gate, frame(withPills = true, seed = 1), 400)
        // A very different frame: they moved.
        assertEquals(
            AutoCaptureGate.Decision.WAITING,
            offer(gate, frame(withPills = true, seed = 9, shift = 60f), 600),
        )
        assertEquals(
            AutoCaptureGate.Decision.WAITING,
            offer(gate, frame(withPills = true, seed = 9, shift = 60f), 900),
        )
    }

    @Test
    fun `an empty surface does not trigger a capture`() {
        val gate = AutoCaptureGate()
        val empty = frame(withPills = false)
        offer(gate, empty.copyOf(), 0)
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, empty.copyOf(), 2_000))
    }

    @Test
    fun `after a failed check it re-arms only when the picture changes`() {
        val gate = AutoCaptureGate()
        val first = frame(withPills = true, seed = 2)
        offer(gate, first.copyOf(), 0)
        offer(gate, first.copyOf(), 200)
        assertEquals(AutoCaptureGate.Decision.CAPTURE, offer(gate, first.copyOf(), 1_300))

        // The check failed, so hold until the scene is different.
        gate.requireChangeFrom(first)
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, first.copyOf(), 3_000))
        assertEquals(AutoCaptureGate.Decision.WAITING, offer(gate, first.copyOf(), 5_000))

        // They spread the pills out: the frame changes, so it arms and fires again.
        val fixed = frame(withPills = true, seed = 2, shift = 45f)
        offer(gate, fixed.copyOf(), 6_000)
        offer(gate, fixed.copyOf(), 6_200)
        assertEquals(AutoCaptureGate.Decision.CAPTURE, offer(gate, fixed.copyOf(), 7_400))
    }

    @Test
    fun `arm clears any change requirement`() {
        val gate = AutoCaptureGate()
        val still = frame(withPills = true)
        offer(gate, still.copyOf(), 0)
        gate.requireChangeFrom(still)
        gate.arm()
        offer(gate, still.copyOf(), 100)
        offer(gate, still.copyOf(), 200)
        assertEquals(AutoCaptureGate.Decision.CAPTURE, offer(gate, still.copyOf(), 1_300))
    }

    @Test
    fun `diagnostics are exposed for the preview overlay`() {
        val gate = AutoCaptureGate()
        offer(gate, frame(withPills = true), 0)
        offer(gate, frame(withPills = true), 200)
        assertTrue(gate.lastBlur > 0f)
        assertTrue(gate.lastForeground > 0f)
    }
}
