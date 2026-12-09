package com.dosed.vision

import kotlin.math.abs

/**
 * When the camera takes the photo by itself.
 *
 * **Nothing calls this. It is a v2 feature and it is wired to nothing** (user, 2026-12-07). Both
 * cameras fired by themselves once the pills were in frame, in focus and steady, with a shutter
 * offered after fifteen seconds of that not happening. Across bc013 to bc019 it did not work on
 * a real phone over a real pill: the hold went from a second to 0.2 s, the comparison moved off
 * the previous frame, a ceiling was added that fired anyway, and the screen still said "Hold
 * still". The shutter is the only thing that captures now. This file and its tests are kept,
 * untouched, for whoever comes back to it; the dead ends are written down in SPEC.md under
 * "The shutter" so they are not walked a second time.
 *
 * **Steady for as little time as it can be.** A second is not a realistic thing to ask of
 * somebody holding a phone over a pill (user, 2026-12-05), and most of what that second was
 * buying is already bought elsewhere: the frame is only offered here once the segmenter has
 * found the reference and the pills in it, which a smeared frame does not allow, and the
 * anchor test below rejects a frame taken mid-swing on its own, with no waiting at all. So the
 * hold is two frames' worth and the rest is left to the camera's own shutter.
 *
 * **It re-arms only once the picture has actually changed.** A motionless phone pointed at a bad
 * frame would otherwise fire again and again at the same bad frame, which is the loop the
 * previous build found and the reason this rule is written down rather than assumed.
 *
 * **Still means still enough, for long enough.** This compared each frame with the one before it
 * and started the second again whenever a single pair differed, which is a test a hand-held phone
 * cannot pass: the picture never stops moving a little, and auto-exposure keeps adjusting the
 * brightness of the whole frame while it settles. The screen read "Hold still" for as long as the
 * person was willing to hold it, and the shutter never fired (user, 2026-12-04).
 *
 * So movement is measured against the frame the steady second started from, not against the last
 * one, and one frame over the line is noise rather than movement: it takes two in a row, and the
 * second of them dates the movement from the first, so a real move still restarts the clock at
 * the moment it began.
 */
class AutoCapture(
    private val holdMillis: Long = 200L,
    /**
     * How far the picture may drift over the steady second and still count as held still.
     *
     * Average luma per cell of an 8 by 8 grid, so this is a whole-frame measure: a pill shifting
     * a couple of pixels moves it very little, and the phone being swung moves it a great deal.
     */
    private val movementThreshold: Double = 6.0,
    /** How different the picture has to be from the one last captured before firing again. */
    private val changeThreshold: Double = 6.0,
) {

    private var anchorSignature: Signature? = null
    private var steadySince: Long? = null
    private var movedSince: Long? = null
    private var capturedSignature: Signature? = null

    /** A cheap summary of a frame: coarse brightness over a grid, which is enough for movement. */
    data class Signature(val cells: DoubleArray) {
        fun differenceFrom(other: Signature): Double {
            if (cells.size != other.cells.size) return Double.MAX_VALUE
            var total = 0.0
            for (i in cells.indices) total += abs(cells[i] - other.cells[i])
            return total / cells.size
        }

        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    enum class Decision {
        /** Not steady yet. Only blur is at stake, so the frame loop's ceiling may fire anyway. */
        WAIT,

        /**
         * The same picture as the one already captured, and the ceiling never overrides this.
         *
         * The two reasons for not firing used to be one answer, and the ceiling could not tell
         * them apart: after a failed check it fired again a second and a half later on a scene
         * nobody had touched, while the screen was saying "The photo retakes itself when the
         * pills change" (user, 2026-12-05). Waiting out blur has a deadline. Waiting for the
         * person to do something does not.
         */
        SAME_AS_LAST,

        /** Steady for long enough, and the picture is not the one already tried. */
        CAPTURE,
    }

    fun offer(signature: Signature, atMillis: Long): Decision {
        val anchor = anchorSignature
        if (anchor == null) {
            anchorSignature = signature
            steadySince = atMillis
            movedSince = null
            return Decision.WAIT
        }

        if (signature.differenceFrom(anchor) > movementThreshold) {
            val began = movedSince
            if (began == null) {
                // One frame out of line is noise, a knock, or the exposure settling.
                movedSince = atMillis
                return Decision.WAIT
            }
            // Two in a row is movement. The second second starts where the movement started.
            anchorSignature = signature
            steadySince = began
            movedSince = null
            return Decision.WAIT
        }
        movedSince = null

        val since = steadySince ?: atMillis.also { steadySince = it }
        if (atMillis - since < holdMillis) return Decision.WAIT

        // The same picture as the one already captured: firing again would ask the person to
        // look at an answer they have already been given.
        capturedSignature?.let {
            if (signature.differenceFrom(it) <= changeThreshold) return Decision.SAME_AS_LAST
        }

        return Decision.CAPTURE
    }

    fun captured(signature: Signature) {
        capturedSignature = signature
        steadySince = null
        movedSince = null
    }

    companion object {
        const val GRID = 8

        /**
         * How long "Hold still" may be asked for once there is something worth photographing.
         *
         * Stillness is only ever about blur. A hand-held phone close over a dime never stops
         * moving a little, so a camera that waits for perfect stillness waits for ever: the
         * screen read "Hold still" for as long as anybody was willing to hold it and the shutter
         * never went (user, 2026-12-05). Once the frame has the right things in it, a slightly
         * soft photograph of them beats no photograph at all, so the wait has a ceiling: a
         * second and a half, and then it fires whatever the hand is doing.
         */
        const val READY_FIRES_ANYWAY_MILLIS = 1_500L

        /** A signature from a downscaled frame: average luma over an 8 by 8 grid. */
        fun signatureOf(pixels: Pixels): Signature {
            val cells = DoubleArray(GRID * GRID)
            val counts = IntArray(GRID * GRID)
            for (y in 0 until pixels.height) {
                val row = y * GRID / pixels.height
                for (x in 0 until pixels.width) {
                    val cell = row * GRID + (x * GRID / pixels.width)
                    cells[cell] += pixels.luma(pixels.indexOf(x, y))
                    counts[cell]++
                }
            }
            for (i in cells.indices) if (counts[i] > 0) cells[i] /= counts[i]
            return Signature(cells)
        }
    }
}
