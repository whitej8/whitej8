package com.pillcheck.vision

/**
 * Finds the open pill organizer in a photo and cuts it into compartments.
 *
 * The organizer is the one large rectangular object in frame, so it is located as the biggest
 * region that differs from the surface, its corners are taken as the extremes of that region,
 * and the whole thing is flattened with [Homography] before being divided into a grid.
 *
 * The long axis carries the days: a 7-day box is seven compartments one way and however many
 * doses a day the other, whichever way up she holds it.
 */
class OrganizerGrid(
    private val segmenter: MedicineSegmenter = MedicineSegmenter(),
) {

    data class Cell(
        val dayIndex: Int,
        val slotIndex: Int,
        /** Bounds inside the flattened image. */
        val box: ImageOps.Box,
    )

    data class Detection(
        val quad: Homography.Quad,
        /** The flattened organizer. */
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val cells: List<Cell>,
        /** True when days run left to right in the flattened image. */
        val daysAcross: Boolean,
    ) {
        override fun equals(other: Any?) = other is Detection && other.cells == cells
        override fun hashCode(): Int = cells.hashCode()
    }

    /**
     * @param days compartments along the day axis
     * @param slotsPerDay compartments per day, in dose order
     */
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        days: Int,
        slotsPerDay: Int,
    ): Detection? {
        if (days < 1 || slotsPerDay < 1) return null
        val quad = findQuad(pixels, width, height) ?: return null

        val daysAcross = quad.widthEstimate >= quad.heightEstimate
        val across = if (daysAcross) days else slotsPerDay
        val down = if (daysAcross) slotsPerDay else days
        val outWidth = (across * CELL_PIXELS).coerceAtMost(MAX_FLAT_EDGE)
        val outHeight = (down * CELL_PIXELS).coerceAtMost(MAX_FLAT_EDGE)

        val flat = Homography.warp(pixels, width, height, quad, outWidth, outHeight) ?: return null

        val cellWidth = outWidth / across
        val cellHeight = outHeight / down
        val cells = mutableListOf<Cell>()
        for (row in 0 until down) {
            for (column in 0 until across) {
                // Inset so the moulded wall between compartments is not read as a pill.
                val inset = (minOf(cellWidth, cellHeight) * WALL_INSET).toInt()
                val box = ImageOps.Box(
                    left = column * cellWidth + inset,
                    top = row * cellHeight + inset,
                    right = (column + 1) * cellWidth - 1 - inset,
                    bottom = (row + 1) * cellHeight - 1 - inset,
                )
                cells += Cell(
                    dayIndex = if (daysAcross) column else row,
                    slotIndex = if (daysAcross) row else column,
                    box = box,
                )
            }
        }
        return Detection(quad, flat, outWidth, outHeight, cells, daysAcross)
    }

    /**
     * Corners of the largest non-surface region, taken as the extremes of x+y and x-y. That is
     * robust to a rotated box and needs no contour approximation.
     */
    fun findQuad(pixels: IntArray, width: Int, height: Int): Homography.Quad? {
        val segmentation = segmenter.segment(pixels, width, height, expectedCount = 1)
        if (segmentation.foregroundFraction < MIN_ORGANIZER_FRACTION) return null

        val background = segmentation.backgroundLab
        var tl: Homography.Pt? = null
        var tr: Homography.Pt? = null
        var br: Homography.Pt? = null
        var bl: Homography.Pt? = null
        var minSum = Float.MAX_VALUE
        var maxSum = -Float.MAX_VALUE
        var minDiff = Float.MAX_VALUE
        var maxDiff = -Float.MAX_VALUE

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val p = pixels[row + x]
                val lab = ImageOps.rgbToLab((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
                if (ImageOps.deltaE(lab, background) <= MedicineSegmenter.FOREGROUND_DELTA_E) continue
                val sum = (x + y).toFloat()
                val diff = (x - y).toFloat()
                if (sum < minSum) { minSum = sum; tl = Homography.Pt(x.toFloat(), y.toFloat()) }
                if (sum > maxSum) { maxSum = sum; br = Homography.Pt(x.toFloat(), y.toFloat()) }
                if (diff > maxDiff) { maxDiff = diff; tr = Homography.Pt(x.toFloat(), y.toFloat()) }
                if (diff < minDiff) { minDiff = diff; bl = Homography.Pt(x.toFloat(), y.toFloat()) }
            }
        }
        val corners = listOfNotNull(tl, tr, br, bl)
        if (corners.size != 4) return null
        val quad = Homography.Quad(tl!!, tr!!, br!!, bl!!)
        // Reject something too small or too squashed to be an organizer.
        if (quad.widthEstimate < width * MIN_EDGE_FRACTION) return null
        if (quad.heightEstimate < height * MIN_EDGE_FRACTION * 0.4f) return null
        return quad
    }

    companion object {
        /** Flattened size per compartment. Enough for a count, small enough to stay fast. */
        const val CELL_PIXELS = 120
        const val MAX_FLAT_EDGE = 1080
        const val WALL_INSET = 0.10f
        const val MIN_ORGANIZER_FRACTION = 0.08f
        const val MIN_EDGE_FRACTION = 0.35f
    }
}
