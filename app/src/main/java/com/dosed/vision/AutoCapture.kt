package com.dosed.vision

import kotlin.math.abs

/**
 * When the camera takes the photo by itself.
 *
 * No shutter tap and no confirm step: the pills are in frame, in focus and steady for about a
 * second, and it fires (SPEC.md section 5).
 *
 * **It re-arms only once the picture has actually changed.** A motionless phone pointed at a bad
 * frame would otherwise fire again and again at the same bad frame, which is the loop the
 * previous build found and the reason this rule is written down rather than assumed.
 */
class AutoCapture(
    private val holdMillis: Long = 1_000L,
    /** How different two frames have to be to count as moved. */
    private val movementThreshold: Double = 4.0,
    /** How different the picture has to be from the one last captured before firing again. */
    private val changeThreshold: Double = 6.0,
) {

    private var lastSignature: Signature? = null
    private var steadySince: Long? = null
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
        /** Not steady yet, or nothing has changed since the last capture. */
        WAIT,

        /** Steady for long enough, and the picture is not the one already tried. */
        CAPTURE,
    }

    fun offer(signature: Signature, atMillis: Long): Decision {
        val previous = lastSignature
        lastSignature = signature

        if (previous == null || signature.differenceFrom(previous) > movementThreshold) {
            steadySince = atMillis
            return Decision.WAIT
        }

        val since = steadySince ?: atMillis.also { steadySince = it }
        if (atMillis - since < holdMillis) return Decision.WAIT

        // The same picture as the one already captured: firing again would ask the person to
        // look at an answer they have already been given.
        capturedSignature?.let {
            if (signature.differenceFrom(it) <= changeThreshold) return Decision.WAIT
        }

        return Decision.CAPTURE
    }

    fun captured(signature: Signature) {
        capturedSignature = signature
        steadySince = null
    }

    /** After a retake is wanted from the start, for instance when the dose screen reopens. */
    fun reset() {
        lastSignature = null
        steadySince = null
        capturedSignature = null
    }

    companion object {
        const val GRID = 8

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
