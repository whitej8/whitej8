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
 * Every number here is carried from that build. They are starting points, not findings.
 */
object QualityGate {

    /** Mean luma below this and there is not enough light to find anything. */
    const val MINIMUM_LUMA = 45.0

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
        var lumaTotal = 0.0
        var clipped = 0
        for (index in 0 until pixels.size) {
            val luma = pixels.luma(index)
            lumaTotal += luma
            if (pixels.red(index) >= CLIPPED_AT &&
                pixels.green(index) >= CLIPPED_AT &&
                pixels.blue(index) >= CLIPPED_AT
            ) {
                clipped++
            }
        }

        val meanLuma = lumaTotal / pixels.size
        if (meanLuma < MINIMUM_LUMA) {
            return Result.Poor("It is too dark to see the pills.", "Turn a light on.")
        }

        if (clipped.toDouble() / pixels.size > MAXIMUM_CLIPPED) {
            return Result.Poor(
                "The light is bouncing off the surface.",
                "Move the pills out of the glare.",
            )
        }

        if (sharpness(pixels) < MINIMUM_SHARPNESS) {
            return Result.Poor("The picture is not sharp.", "Hold the phone still.")
        }

        return Result.Fine
    }

    /**
     * Laplacian variance: the spread of the second derivative, which collapses when nothing in
     * the frame has an edge. Four hundred lines of Kotlin instead of a native library, which is
     * what keeps the APK free of OpenCV and its ABI splits.
     */
    fun sharpness(pixels: Pixels): Double {
        if (pixels.width < 3 || pixels.height < 3) return 0.0
        var total = 0.0
        var totalSquared = 0.0
        var count = 0

        for (y in 1 until pixels.height - 1) {
            for (x in 1 until pixels.width - 1) {
                val index = pixels.indexOf(x, y)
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
