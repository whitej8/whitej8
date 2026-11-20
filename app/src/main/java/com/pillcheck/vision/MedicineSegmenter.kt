package com.pillcheck.vision

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Step 3, the MVP version: find the medicines as whatever stands out from the surface they are
 * on. Any surface works -- hand, counter, cup lid, the contents of an organizer compartment --
 * so the background is estimated from the image rather than assumed to be skin.
 *
 * Phase 4 replaces this with a MediaPipe object detector trained offline (see [PillDetector]).
 * This stays as the fallback, and as the thing that measures the pills against each other,
 * which the detector does not give.
 */
class MedicineSegmenter(
    private val minAreaFraction: Float = MIN_AREA_FRACTION,
    private val maxAreaFraction: Float = MAX_AREA_FRACTION,
    private val foregroundDeltaE: Float = FOREGROUND_DELTA_E,
) {

    data class Segmentation(
        val items: List<ImageOps.Blob>,
        /** True when a blob looks like two or more medicines in contact. */
        val touchingSuspected: Boolean,
        /** Lab colour of the surface, kept for diagnostics. */
        val backgroundLab: FloatArray,
        /** How much of the frame differs from the surface at all. */
        val foregroundFraction: Float,
    ) {
        override fun equals(other: Any?) = other is Segmentation && other.items == items
        override fun hashCode(): Int = items.hashCode()
    }

    /**
     * @param expectedCount how many medicines the dose expects, which is what makes the
     *   single-blob "these are touching"call possible at all
     */
    fun segment(
        pixels: IntArray,
        width: Int,
        height: Int,
        expectedCount: Int = 1,
    ): Segmentation {
        val background = ImageOps.dominantLab(pixels)
        val mask = BooleanArray(pixels.size)
        var foreground = 0
        for (i in pixels.indices) {
            val p = pixels[i]
            val lab = ImageOps.rgbToLab((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            if (ImageOps.deltaE(lab, background) > foregroundDeltaE) {
                mask[i] = true
                foreground++
            }
        }

        val total = pixels.size
        val minArea = (total * minAreaFraction).toInt().coerceAtLeast(24)
        val maxArea = (total * maxAreaFraction).toInt()
        val blobs = ImageOps.connectedComponents(mask, width, height, minArea)
            .filter { it.area <= maxArea }
            // A long thin streak is a shadow edge or a counter seam, not a tablet.
            .filter { it.aspectRatio > MIN_ASPECT_RATIO }

        return Segmentation(
            items = blobs,
            touchingSuspected = looksTouching(blobs, expectedCount),
            backgroundLab = background,
            foregroundFraction = foreground.toFloat() / total,
        )
    }

    /**
     * Two tablets in contact merge into one blob. Asking them to spread them out is cheaper and
     * more honest than guessing how many are in the clump.
     *
     * Two signals, because one is not enough:
     *  - with several blobs, a clump is much larger than its neighbours and much less round;
     *  - with every pill merged there are no neighbours to compare against, so the only honest
     *    discriminator is shape, and it is used **only** when the dose expects more pills than
     *    were found. Circularity separates the cases with room to spare: a single round tablet
     *    is above 0.9, a capsule about 0.8, two touching rounds about 0.6, and a merged strip
     *    about 0.5 -- so the threshold leaves capsules alone.
     */
    private fun looksTouching(blobs: List<ImageOps.Blob>, expectedCount: Int): Boolean {
        if (blobs.isEmpty()) return false
        if (blobs.size > 1) {
            val areas = blobs.map { it.area }.sorted()
            val median = areas[areas.size / 2].toFloat()
            if (blobs.any { it.area > median * TOUCHING_AREA_RATIO && it.circularity < 0.6f }) {
                return true
            }
        }
        if (expectedCount > blobs.size) {
            return blobs.any { it.circularity < MERGED_CIRCULARITY }
        }
        return false
    }

    /**
     * Relative size is measured between the medicines in the frame -- longest axis over the
     * median longest axis -- so how close they held the phone cancels out without needing a
     * reference object such as a palm.
     */
    fun relativeSizes(blobs: List<ImageOps.Blob>): List<Float> {
        if (blobs.isEmpty()) return emptyList()
        val axes = blobs.map { max(it.box.width, it.box.height).toFloat() }
        val sorted = axes.sorted()
        val median = sorted[sorted.size / 2].takeIf { it > 0f } ?: return axes.map { 1f }
        return axes.map { it / median }
    }

    /** Distance between blob centres, used by the fill check to assign pills to compartments. */
    fun centreDistance(a: ImageOps.Blob, b: ImageOps.Blob): Float {
        val ax = (a.box.left + a.box.right) / 2f
        val ay = (a.box.top + a.box.bottom) / 2f
        val bx = (b.box.left + b.box.right) / 2f
        val by = (b.box.top + b.box.bottom) / 2f
        return sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
    }

    companion object {
        const val MIN_AREA_FRACTION = 0.0015f
        const val MAX_AREA_FRACTION = 0.25f

        /** Roughly "a person would call these two different colours". */
        const val FOREGROUND_DELTA_E = 18f
        const val MIN_ASPECT_RATIO = 0.18f
        const val TOUCHING_AREA_RATIO = 1.9f

        /** Below a capsule (about 0.8) and above a merged clump (about 0.5-0.6). */
        const val MERGED_CIRCULARITY = 0.70f

        /** Below this there is nothing to look at: usually a same-colour surface. */
        const val MIN_FOREGROUND_FRACTION = 0.004f
    }
}
