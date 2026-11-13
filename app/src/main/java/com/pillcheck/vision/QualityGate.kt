package com.pillcheck.vision

/**
 * Step 1 of the pipeline. Rejecting a bad photo in 50 ms and asking for a retake beats spending
 * three seconds producing a confident wrong answer.
 */
class QualityGate(
    private val minBlurVariance: Float = MIN_BLUR_VARIANCE,
    private val maxClippedHighlights: Float = MAX_CLIPPED_HIGHLIGHTS,
    private val minMeanLuma: Float = MIN_MEAN_LUMA,
    private val minPalmFraction: Float = MIN_PALM_FRACTION,
) {

    enum class Reason(val message: String) {
        BLUR("Too blurry — hold still and try again"),
        GLARE("Too much glare — tilt away from the light"),
        TOO_DARK("Too dark — move somewhere brighter"),
        NO_PALM("Can't see your palm — fill the outline"),
    }

    data class Result(
        val passed: Boolean,
        val reason: Reason? = null,
        val blurVariance: Float = 0f,
        val palmFraction: Float = 0f,
    )

    fun check(pixels: IntArray, width: Int, height: Int): Result {
        val gray = ImageOps.toGray(pixels)
        val blur = ImageOps.laplacianVariance(gray, width, height)
        val exposure = ImageOps.exposure(gray)
        val skin = ImageOps.skinMask(pixels)
        val palmFraction = skin.count { it }.toFloat() / skin.size

        // Order matters, and exposure comes first on purpose. Skin detection needs light: a
        // palm photographed in the dark reads as "no palm", which would send her to fix the
        // wrong thing. Tell her it is too dark, because it is.
        val reason = when {
            exposure.mean < minMeanLuma -> Reason.TOO_DARK
            palmFraction < minPalmFraction -> Reason.NO_PALM
            exposure.clippedHigh > maxClippedHighlights -> Reason.GLARE
            blur < minBlurVariance -> Reason.BLUR
            else -> null
        }
        return Result(
            passed = reason == null,
            reason = reason,
            blurVariance = blur,
            palmFraction = palmFraction,
        )
    }

    companion object {
        /** Tuned on a 720 px long edge, which is what the pipeline downscales to. */
        const val MIN_BLUR_VARIANCE = 110f
        const val MAX_CLIPPED_HIGHLIGHTS = 0.10f
        const val MIN_MEAN_LUMA = 45f
        const val MIN_PALM_FRACTION = 0.18f
    }
}
