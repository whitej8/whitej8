package com.pillcheck.vision

/**
 * Steps 1 and 2 of the pipeline, in the spec's order: exposure and glare, then blur.
 *
 * Exposure comes first on purpose. Finding medicines needs light, so a dark frame would
 * otherwise be reported as "can't find the medicines" and send them to fix the wrong thing.
 */
class QualityGate(
    private val minBlurVariance: Float = MIN_BLUR_VARIANCE,
    private val maxClippedHighlights: Float = MAX_CLIPPED_HIGHLIGHTS,
    private val minMeanLuma: Float = MIN_MEAN_LUMA,
) {

    enum class Reason(val message: String) {
        TOO_DARK("Too dark. Turn on a light or move somewhere brighter."),
        GLARE("Glare on the pills. Tilt the phone or move away from the light."),
        BLURRY("Blurry. Hold steady and tap the screen to focus."),
    }

    data class Result(
        val passed: Boolean,
        val reason: Reason? = null,
        val blurVariance: Float = 0f,
        val meanLuma: Float = 0f,
        val clippedHighlights: Float = 0f,
    )

    fun check(pixels: IntArray, width: Int, height: Int): Result {
        val gray = ImageOps.toGray(pixels)
        val exposure = ImageOps.exposure(gray)
        // The sharpest tile, not the whole frame: a single tablet on a plain surface is mostly
        // flat background, and averaging over it called sharp photos blurry.
        val blur = ImageOps.sharpestTileVariance(gray, width, height)

        val reason = when {
            exposure.mean < minMeanLuma -> Reason.TOO_DARK
            exposure.clippedHigh > maxClippedHighlights -> Reason.GLARE
            blur < minBlurVariance -> Reason.BLURRY
            else -> null
        }
        return Result(
            passed = reason == null,
            reason = reason,
            blurVariance = blur,
            meanLuma = exposure.mean,
            clippedHighlights = exposure.clippedHigh,
        )
    }

    companion object {
        /** Tuned on a 720 px long edge, which is what the pipeline downscales to. */
        const val MIN_BLUR_VARIANCE = 110f
        const val MAX_CLIPPED_HIGHLIGHTS = 0.10f
        const val MIN_MEAN_LUMA = 45f
    }
}
