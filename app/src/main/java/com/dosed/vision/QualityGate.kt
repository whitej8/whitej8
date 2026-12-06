package com.dosed.vision

import kotlin.math.abs

/**
 * Whether the frame is worth looking at, before anything tries to find a pill in it.
 *
 * **Exposure is checked first, and that order is not incidental.** The previous build reported
 * "can't see the medicines" for a frame that was simply too dark, because finding them needs
 * light, and the person was left trying to arrange pills that were never the problem (SPEC.md
 * section 5).
 *
 * **It judges the subject, not the surface.** It used to take the mean luma of the whole frame,
 * which is a measurement the app's own instructions break: a pill goes on a **dark** surface, so
 * the surface is most of the frame and drags the mean down however well lit the pill is. On a
 * black background it reported too little light and, because a flat black field has almost no
 * edges in it, it could report a sharp pill as blurred as well (user, 2026-12-04). So the light
 * is read off the brightest part of the frame and the sharpness off the lit pixels only, which
 * between them are the pill and the card: the two things that have to be lit and in focus.
 *
 * Every number here is a starting point, not a finding.
 */
object QualityGate {

    /**
     * How bright the lit part of the frame has to be, out of 255.
     *
     * Read at the [BRIGHTEST_FRACTION] percentile rather than the maximum, so one specular
     * highlight cannot pass a dark frame on its own.
     */
    const val MINIMUM_SUBJECT_LUMA = 90.0

    /**
     * The top of the histogram that counts as the subject.
     *
     * One percent, because the subject can be small: a pill on a dark surface with no card
     * beside it is a couple of percent of the frame at the framing this app asks for. Small
     * enough to find the pill, large enough that a single specular highlight cannot carry a
     * dark frame on its own.
     */
    const val BRIGHTEST_FRACTION = 0.01

    /** More than this fraction of the frame blown out and the pills are washed away. */
    const val MAXIMUM_CLIPPED = 0.10

    /** Laplacian variance below this is out of focus. */
    const val MINIMUM_SHARPNESS = 110.0

    private const val CLIPPED_AT = 250

    sealed interface Result {
        data object Fine : Result

        /**
         * Something about the frame itself, said with the one change that would fix it. A real
         * limit is reported as a limit rather than looped on.
         */
        data class Poor(val problem: String, val fix: String) : Result
    }

    fun check(pixels: Pixels): Result {
        val histogram = IntArray(256)
        var clipped = 0
        for (index in 0 until pixels.size) {
            histogram[pixels.luma(index).toInt().coerceIn(0, 255)]++
            if (pixels.red(index) >= CLIPPED_AT &&
                pixels.green(index) >= CLIPPED_AT &&
                pixels.blue(index) >= CLIPPED_AT
            ) {
                clipped++
            }
        }

        val subjectLuma = subjectLuma(histogram, pixels.size)
        if (subjectLuma < MINIMUM_SUBJECT_LUMA) {
            return Result.Poor("Too dark to see the pills.", "Turn a light on and try again.")
        }

        if (clipped.toDouble() / pixels.size > MAXIMUM_CLIPPED) {
            return Result.Poor(
                "Glare on the surface.",
                "Move the pills out of the glare and try again.",
            )
        }

        // Half the subject's own brightness: everything the camera can see as an object, and
        // none of the surface it was deliberately put on.
        if (sharpness(pixels, litAbove = subjectLuma / 2.0) < MINIMUM_SHARPNESS) {
            return Result.Poor("Photo not sharp.", "Hold the phone still and try again.")
        }

        return Result.Fine
    }

    /** The luma at the top [BRIGHTEST_FRACTION] of the histogram: how lit the subject is. */
    private fun subjectLuma(histogram: IntArray, total: Int): Double {
        if (total <= 0) return 0.0
        val wanted = (total * (1.0 - BRIGHTEST_FRACTION)).toInt().coerceIn(0, total - 1)
        var seen = 0
        for (value in 0..255) {
            seen += histogram[value]
            if (seen > wanted) return value.toDouble()
        }
        return 255.0
    }

    /**
     * Laplacian variance: the spread of the second derivative, which collapses when nothing in
     * the frame has an edge. Four hundred lines of Kotlin instead of a native library, which is
     * what keeps the APK free of OpenCV and its ABI splits.
     */
    @JvmOverloads
    fun sharpness(pixels: Pixels, litAbove: Double = 0.0): Double {
        if (pixels.width < 3 || pixels.height < 3) return 0.0
        var total = 0.0
        var totalSquared = 0.0
        var count = 0

        for (y in 1 until pixels.height - 1) {
            for (x in 1 until pixels.width - 1) {
                val index = pixels.indexOf(x, y)
                if (pixels.luma(index) < litAbove) continue
                val value = abs(
                    4.0 * pixels.luma(index) -
                        pixels.luma(index - 1) -
                        pixels.luma(index + 1) -
                        pixels.luma(index - pixels.width) -
                        pixels.luma(index + pixels.width),
                )
                total += value
                totalSquared += value * value
                count++
            }
        }

        if (count == 0) return 0.0
        val mean = total / count
        return (totalSquared / count) - (mean * mean)
    }
}
