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

        // Nothing has changed, so there is nothing new to tell the person.
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(still, 2_200))
        assertEquals(AutoCapture.Decision.WAIT, capture.offer(still, 5_000))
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
}
