package com.pillcheck.vision

/**
 * Step 2, the MVP version: find the palm as the largest skin region, then take the things inside
 * it that are *not* skin as the pills.
 *
 * Phase 3 replaces this with a MediaPipe object detector fine-tuned on her own logged photos
 * (see [PillDetector]); this stays as the fallback for a phone with no detector model bundled,
 * and as the thing that measures palm width, which the detector does not give.
 */
class PillSegmenter(
    private val minPillAreaFraction: Float = MIN_PILL_AREA_FRACTION,
    private val maxPillAreaFraction: Float = MAX_PILL_AREA_FRACTION,
) {

    data class Segmentation(
        val palm: ImageOps.Box,
        /** Palm width in pixels: the yardstick every relative size is measured against. */
        val palmWidth: Int,
        val pills: List<ImageOps.Blob>,
        /** Blobs that look like two or more touching pills. Forces a "Can't tell". */
        val overlappingSuspected: Boolean,
    )

    fun segment(pixels: IntArray, width: Int, height: Int): Segmentation? {
        val skin = ImageOps.skinMask(pixels)
        val palmBlobs = ImageOps.connectedComponents(
            mask = skin,
            width = width,
            height = height,
            minArea = (pixels.size * 0.05f).toInt(),
        )
        val palm = palmBlobs.firstOrNull() ?: return null
        val palmArea = palm.area

        // Candidate pill pixels: inside the palm's bounding box, not skin, and inset from the
        // box edge so the shadow around the hand does not read as a pill.
        val inset = (minOf(palm.box.width, palm.box.height) * EDGE_INSET_FRACTION).toInt()
        val candidate = BooleanArray(pixels.size)
        for (y in (palm.box.top + inset)..(palm.box.bottom - inset)) {
            if (y < 0 || y >= height) continue
            val row = y * width
            for (x in (palm.box.left + inset)..(palm.box.right - inset)) {
                if (x < 0 || x >= width) continue
                val i = row + x
                candidate[i] = !skin[i]
            }
        }

        val minArea = (palmArea * minPillAreaFraction).toInt().coerceAtLeast(24)
        val maxArea = (palmArea * maxPillAreaFraction).toInt()
        val blobs = ImageOps.connectedComponents(candidate, width, height, minArea)
            .filter { it.area <= maxArea }

        // A blob much bigger than the median with a low circularity is almost always two pills
        // touching. Better to ask for a retake than to guess which two.
        val overlapping = if (blobs.size >= 2) {
            val median = blobs.map { it.area }.sorted()[blobs.size / 2].toFloat()
            blobs.any { it.area > median * OVERLAP_AREA_RATIO && it.circularity < 0.55f }
        } else {
            blobs.any { it.circularity < 0.35f && it.aspectRatio > 0.75f }
        }

        return Segmentation(
            palm = palm.box,
            palmWidth = palm.box.width,
            pills = blobs,
            overlappingSuspected = overlapping,
        )
    }

    companion object {
        const val MIN_PILL_AREA_FRACTION = 0.0015f
        const val MAX_PILL_AREA_FRACTION = 0.18f
        const val EDGE_INSET_FRACTION = 0.06f
        const val OVERLAP_AREA_RATIO = 1.9f
    }
}
