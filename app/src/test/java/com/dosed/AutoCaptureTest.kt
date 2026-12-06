package com.dosed

import com.dosed.vision.AutoCapture
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rule the previous build learned the hard way: never fire twice at the same bad frame.
 */
class AutoCaptureTest {

    private fun signature(value: Double) =
        AutoCapture.Signature(DoubleArray(AutoCapture.GRID * AutoCapture.GRID) { value })

    @Test
    fun `it fires once the picture has been still for long enough`() {
        val capture = AutoCapture(holdMillis = 1_000)
        val still = signature(100.0)

        assertEquals(AutoCapture.Decision.WAIT, capture.offer(still, 0))
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(still, 500))
        assertEquals(AutoCapture.Decision.CAPTURE, capture.offer(still, 1_100))
    }

    @Test
    fun `movement starts the hold again`() {
        val capture = AutoCapture(holdMillis = 1_000)

        capture.offer(signature(100.0), 0)
        capture.offer(signature(100.0), 900)
        // A hand moves across the frame at 950.
        capture.offer(signature(140.0), 950)
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(signature(140.0), 1_600))
        assertEquals(AutoCapture.Decision.CAPTURE, capture.offer(signature(140.0), 2_000))
    }

    @Test
    fun `a motionless phone does not fire twice at the same frame`() {
        val capture = AutoCapture(holdMillis = 1_000)
        val still = signature(100.0)

        capture.offer(still, 0)
        assertEquals(AutoCapture.Decision.CAPTURE, capture.offer(still, 1_100))
        capture.captured(still)

        // Nothing has changed, so there is nothing new to tell the person. The capture reset
        // the steady clock, so the first second back is an ordinary WAIT on stillness, and
        // after that it is SAME_AS_LAST: a different answer from WAIT, because the frame
        // loop's ceiling fires through WAIT once it has waited long enough and must never
        // fire through this one.
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(still, 2_200))
        assertEquals(AutoCapture.Decision.SAME_AS_LAST, capture.offer(still, 5_000))
        assertEquals(AutoCapture.Decision.SAME_AS_LAST, capture.offer(still, 30_000))
    }

    @Test
    fun `it fires again once the pills actually change`() {
        val capture = AutoCapture(holdMillis = 1_000)
        val before = signature(100.0)

        capture.offer(before, 0)
        capture.offer(before, 1_100)
        capture.captured(before)

        // A pill is put back: the picture changes, and the hold starts again.
        val after = signature(130.0)
        capture.offer(after, 2_000)
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(after, 2_400))
        assertEquals(AutoCapture.Decision.CAPTURE, capture.offer(after, 3_100))
    }

    /**
     * The failure on the phone: a hand holding a phone never stops moving, and the shutter has to
     * fire anyway (user, 2026-12-04).
     */
    @Test
    fun `a hand-held phone still fires`() {
        val capture = AutoCapture(holdMillis = 1_000)
        var decision = AutoCapture.Decision.WAIT

        // Fifteen frames a second for two seconds, each a little different from the last.
        for (frame in 0..30) {
            val wobble = listOf(0.0, 2.5, -1.5, 3.0, -2.0, 1.0)[frame % 6]
            decision = capture.offer(signature(100.0 + wobble), frame * 66L)
            if (decision == AutoCapture.Decision.CAPTURE) break
        }

        assertEquals(AutoCapture.Decision.CAPTURE, decision)
    }

    /** Exposure settling, or a knock: one frame out of line is not the phone being moved. */
    @Test
    fun `one odd frame does not start the hold again`() {
        val capture = AutoCapture(holdMillis = 1_000)
        val still = signature(100.0)

        capture.offer(still, 0)
        capture.offer(still, 300)
        capture.offer(signature(160.0), 600)
        capture.offer(still, 900)

        assertEquals(AutoCapture.Decision.CAPTURE, capture.offer(still, 1_100))
    }

    /** Being forgiving about jitter is not being forgiving about a phone on the move. */
    @Test
    fun `a phone being panned never fires`() {
        val capture = AutoCapture(holdMillis = 1_000)

        for (frame in 0..60) {
            val decision = capture.offer(signature(60.0 + frame * 4.0), frame * 66L)
            assertEquals(AutoCapture.Decision.WAIT, decision)
        }
    }
}
