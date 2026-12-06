package com.dosed

import com.dosed.vision.CaptureGate
import com.dosed.vision.CardScale
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.QualityGate
import com.dosed.vision.Segmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream

/**
 * Real frames off the phone, from walkthroughs where the shutter never fired.
 *
 * A folic acid tablet and a PayPal card on a dark leather chair, lit by a room, photographed
 * twice a few hours apart (user, 2026-12-04). Everything else in this suite is a synthetic shape
 * passing thresholds chosen for synthetic shapes. These are the only frames in it that came out
 * of a camera, and the numbers they produce are the only evidence any of those thresholds has
 * ever been measured against.
 *
 * They are stored as raw ARGB rather than as PNGs because unit tests compile against
 * `android.jar`, where `java.awt` and `ImageIO` do not exist. `tools/frame_fixture.py` makes one
 * from a screenshot: the preview area cropped out from behind the overlay, then scaled to 320
 * wide, which is the width `onFrame` works at.
 */
class RealFrameTest {

    private val frames = listOf("card-and-pill-on-leather", "card-and-pill-on-leather-2")

    private fun frame(name: String): Pixels {
        val stream = requireNotNull(
            javaClass.getResourceAsStream("/frames/$name.argb"),
        ) { "$name is missing from test resources" }
        DataInputStream(stream.buffered()).use { data ->
            val width = data.readInt()
            val height = data.readInt()
            val argb = IntArray(width * height) { data.readInt() }
            return Pixels(width, height, argb)
        }
    }

    private fun each(check: (String, Pixels) -> Unit) = frames.forEach { check(it, frame(it)) }

    @Test
    fun `they are well enough lit and in focus`() {
        each { name, pixels ->
            assertEquals(name, QualityGate.Result.Fine, QualityGate.check(pixels))
        }
    }

    /**
     * What actually went wrong: a fixed threshold called 68% of a leather chair foreground, the
     * chair, the card and the pill came back as one blob of two thirds of the frame, the blob was
     * thrown away for being too big, and the segmenter found nothing at all.
     */
    @Test
    fun `the surface is not mistaken for the subject`() {
        each { name, pixels ->
            val lab = LabImage(pixels)
            val background = Segmenter.background(lab)
            val delta = Segmenter.foregroundDelta(lab, background)
            val foreground = (0 until pixels.size).count {
                lab.at(it).distanceTo(background) >= delta
            }

            assertTrue(
                "$name: foreground $foreground of ${pixels.size}",
                foreground < pixels.size * Segmenter.MAXIMUM_FOREGROUND_FRACTION,
            )
        }
    }

    /** The card is lying at about twenty degrees, which is how people put a card down. */
    @Test
    fun `the card is found at an angle`() {
        each { name, pixels ->
            val scale = CardScale.find(LabImage(pixels))

            assertNotNull(name, scale)
            assertTrue("$name: $scale", scale!!.mmPerPixel > 0.2 && scale.mmPerPixel < 0.6)
        }
    }

    /**
     * One tablet, and nothing else. The card's chip and its printing are pill-sized pieces lying
     * inside the card's outline, and on the second frame they were counted as two more pills.
     */
    @Test
    fun `the tablet is the one pill in frame`() {
        each { name, pixels ->
            assertEquals(name, 1, CaptureGate.pillRegions(LabImage(pixels)).size)
        }
    }

    /** The whole point: these were in front of the camera and the shutter never fired. */
    @Test
    fun `the gate is ready for them`() {
        each { name, pixels ->
            assertEquals(
                name,
                CaptureGate.Verdict.Ready,
                CaptureGate.forReference(LabImage(pixels)),
            )
        }
    }
}
