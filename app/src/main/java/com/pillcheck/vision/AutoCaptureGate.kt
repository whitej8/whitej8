package com.pillcheck.vision

import kotlin.math.abs

/**
 * Decides when the camera should take the photo by itself.
 *
 * The spec's rule: fire once the medicines are in frame, in focus and steady for about a
 * second. All three can be read from the preview's luma plane alone, which is why this works at
 * preview frame rate without converting anything to a bitmap.
 *
 * After a failed check it re-arms only once the frame actually changes -- they moved a pill, or
 * the light changed -- so a retake needs no tap but a motionless phone does not fire twice at
 * the same wrong picture.
 *
 * Pure state machine over small float arrays, so the timing rules are testable.
 */
class AutoCaptureGate(
    private val steadyMillis: Long = STEADY_MILLIS,
    private val minBlurVariance: Float = MIN_BLUR_VARIANCE,
    private val maxMotion: Float = MAX_MOTION,
    private val changeThreshold: Float = CHANGE_THRESHOLD,
    private val minForegroundFraction: Float = MIN_FOREGROUND_FRACTION,
) {

    enum class Decision {
        /** Not yet: out of focus, moving, nothing in frame, or not steady long enough. */
        WAITING,

        /** Take the photo now. */
        CAPTURE,
    }

    private var previous: FloatArray? = null
    private var steadySince: Long? = null
    private var armed: Boolean = true
    private var changeReference: FloatArray? = null

    /** Last computed diagnostics, for the preview overlay. */
    var lastMotion: Float = Float.MAX_VALUE
        private set
    var lastBlur: Float = 0f
        private set
    var lastForeground: Float = 0f
        private set

    /** Ready to fire again, with no frame-change requirement. */
    fun arm() {
        armed = true
        changeReference = null
        steadySince = null
    }

    fun disarm() {
        armed = false
        steadySince = null
    }

    /**
     * Called after a failed check: stay disarmed until the picture is meaningfully different
     * from [reference], which is the frame that failed.
     */
    fun requireChangeFrom(reference: FloatArray) {
        armed = false
        steadySince = null
        changeReference = reference.copyOf()
    }

    /**
     * @param luma downsampled luma, 0..255
     * @return [Decision.CAPTURE] at most once per arming
     */
    fun offer(luma: FloatArray, width: Int, height: Int, nowMillis: Long): Decision {
        val blur = ImageOps.laplacianVariance(luma, width, height)
        val motion = previous?.let { meanAbsDifference(it, luma) } ?: Float.MAX_VALUE
        val foreground = foregroundFraction(luma)
        previous = luma.copyOf()
        lastBlur = blur
        lastMotion = motion
        lastForeground = foreground

        // Re-arm once the scene has changed from the frame that failed.
        changeReference?.let { reference ->
            if (meanAbsDifference(reference, luma) >= changeThreshold) {
                armed = true
                changeReference = null
            }
        }
        if (!armed) return Decision.WAITING

        val usable = blur >= minBlurVariance &&
            motion <= maxMotion &&
            foreground >= minForegroundFraction
        if (!usable) {
            steadySince = null
            return Decision.WAITING
        }

        val since = steadySince ?: nowMillis.also { steadySince = it }
        if (nowMillis - since < steadyMillis) return Decision.WAITING

        // One capture per arming.
        armed = false
        steadySince = null
        return Decision.CAPTURE
    }

    fun reset() {
        previous = null
        steadySince = null
        changeReference = null
        armed = true
    }

    private fun meanAbsDifference(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return Float.MAX_VALUE
        var sum = 0.0
        for (i in a.indices) sum += abs(a[i] - b[i])
        return (sum / a.size).toFloat()
    }

    /**
     * How much of the frame differs from the most common brightness. A hand or counter with
     * nothing on it is nearly uniform; medicines on it are not.
     */
    private fun foregroundFraction(luma: FloatArray): Float {
        if (luma.isEmpty()) return 0f
        val histogram = IntArray(32)
        for (value in luma) histogram[(value / 8f).toInt().coerceIn(0, 31)]++
        var mode = 0
        for (i in histogram.indices) if (histogram[i] > histogram[mode]) mode = i
        val modeLuma = mode * 8f + 4f
        var differing = 0
        for (value in luma) if (abs(value - modeLuma) > FOREGROUND_LUMA_DELTA) differing++
        return differing.toFloat() / luma.size
    }

    companion object {
        /** "About 1 second" from the spec. */
        const val STEADY_MILLIS = 1_000L

        /** Lower than the full gate's: preview frames are smaller and softer. */
        const val MIN_BLUR_VARIANCE = 55f

        /** Mean luma change per pixel between frames that still counts as holding still. */
        const val MAX_MOTION = 3.5f

        /** How different the scene has to look before auto-capture re-arms. */
        const val CHANGE_THRESHOLD = 6.0f

        const val MIN_FOREGROUND_FRACTION = 0.01f
        const val FOREGROUND_LUMA_DELTA = 28f

        /** Preview analysis size. Big enough for focus and motion, small enough to be free. */
        const val ANALYSIS_WIDTH = 160
        const val ANALYSIS_HEIGHT = 120
    }
}
