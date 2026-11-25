package com.dosed.vision

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finding the pills in a frame, by colour rather than by a trained model.
 *
 * `pill_detector.tflite` is deliberately not built: finding pills is the part colour and contour
 * segmentation covers, and training a detector is out of scope. What cannot be done this way is
 * telling two white tablets apart, which is the embedder's job, not this one (SPEC.md section 5).
 *
 * Every number here is carried from the previous build and is a starting point, not a finding.
 */
object Segmenter {

    /** Keep regions between these fractions of the frame. Smaller is noise, larger is the hand. */
    const val MINIMUM_AREA_FRACTION = 0.0015
    const val MAXIMUM_AREA_FRACTION = 0.25

    /** How far from the background colour a pixel has to be to be part of something. */
    const val BACKGROUND_DELTA_E = 18.0

    /** Thinner than this and it is an edge or a shadow, not a pill. */
    const val MINIMUM_ASPECT = 0.18

    /**
     * Treat a region as two touching pills when it is this much bigger than a single pill **and**
     * its circularity is below the threshold. Both conditions are needed: on area alone a lone
     * capsule reads as two tablets stuck together, which the previous build got wrong.
     */
    const val TOUCHING_AREA_RATIO = 1.9
    const val TOUCHING_CIRCULARITY = 0.70

    data class Region(
        val pixelIndices: IntArray,
        val area: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val perimeter: Int,
    ) {
        val width: Int get() = right - left + 1
        val height: Int get() = bottom - top + 1
        val longSide: Int get() = max(width, height)
        val shortSide: Int get() = min(width, height)

        /** Short over long: 1.0 round, about 0.4 a capsule. Scale free on purpose. */
        val aspect: Double get() = if (longSide == 0) 0.0 else shortSide.toDouble() / longSide

        /** 4πA/P², 1.0 a circle. Also scale free. */
        val circularity: Double
            get() = if (perimeter == 0) 0.0 else (4.0 * PI * area) / (perimeter.toDouble() * perimeter)

        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    /**
     * The background colour, estimated as the most common one. A dose photo is mostly whatever
     * the pills are lying on, which is the one thing the app never asks the user to choose.
     */
    fun background(lab: LabImage): Lab {
        val buckets = HashMap<Int, Int>()
        val pixels = lab.pixels
        val step = max(1, pixels.size / 20_000)
        var index = 0
        while (index < pixels.size) {
            val key = (pixels.red(index) / 16 shl 8) or (pixels.green(index) / 16 shl 4) or
                (pixels.blue(index) / 16)
            buckets[key] = (buckets[key] ?: 0) + 1
            index += step
        }
        val common = buckets.maxByOrNull { it.value }?.key ?: 0
        return Lab.ofRgb(
            ((common shr 8) and 0xF) * 16 + 8,
            ((common shr 4) and 0xF) * 16 + 8,
            (common and 0xF) * 16 + 8,
        )
    }

    /**
     * Everything that is not the background, as connected regions.
     *
     * [expectedCount] is used only to size a single pill when deciding whether one blob is two
     * pills touching. The expectation is a prior for splitting, never a number to be verified.
     */
    fun regions(lab: LabImage, expectedCount: Int = 0): List<Region> {
        val pixels = lab.pixels
        val backgroundColour = background(lab)
        val foreground = BooleanArray(pixels.size)
        for (index in 0 until pixels.size) {
            foreground[index] = lab.at(index).distanceTo(backgroundColour) >= BACKGROUND_DELTA_E
        }

        val found = connectedComponents(foreground, pixels.width, pixels.height)
        val minimum = (pixels.size * MINIMUM_AREA_FRACTION).toInt().coerceAtLeast(12)
        val maximum = (pixels.size * MAXIMUM_AREA_FRACTION).toInt()

        val kept = found.filter { it.area in minimum..maximum && it.aspect >= MINIMUM_ASPECT }
        return kept.flatMap { region -> splitIfTouching(region, kept, expectedCount) }
    }

    /**
     * A blob that is far bigger than a single pill and not round is two pills against each other.
     * It is reported as two regions sharing the blob's shape, because what matters next is how
     * many there are rather than exactly where the join is.
     */
    private fun splitIfTouching(
        region: Region,
        all: List<Region>,
        expectedCount: Int,
    ): List<Region> {
        if (expectedCount <= 0 || all.size >= expectedCount) return listOf(region)

        val single = all.map { it.area }.sorted().let { areas ->
            if (areas.isEmpty()) return listOf(region) else areas[areas.size / 2]
        }
        if (single <= 0) return listOf(region)

        val ratio = region.area.toDouble() / single
        if (ratio < TOUCHING_AREA_RATIO || region.circularity >= TOUCHING_CIRCULARITY) {
            return listOf(region)
        }

        val pieces = ratio.toInt().coerceIn(2, max(2, expectedCount))
        return List(pieces) { region.copy(area = region.area / pieces) }
    }

    private fun connectedComponents(
        foreground: BooleanArray,
        width: Int,
        height: Int,
    ): List<Region> {
        val seen = BooleanArray(foreground.size)
        val regions = mutableListOf<Region>()
        val stack = ArrayDeque<Int>()

        for (start in foreground.indices) {
            if (!foreground[start] || seen[start]) continue

            stack.clear()
            stack.addLast(start)
            seen[start] = true
            val members = mutableListOf<Int>()
            var left = width
            var right = 0
            var top = height
            var bottom = 0
            var perimeter = 0

            while (stack.isNotEmpty()) {
                val index = stack.removeLast()
                members += index
                val x = index % width
                val y = index / width
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y

                var edges = 0
                for ((dx, dy) in NEIGHBOURS) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
                        edges++
                        continue
                    }
                    val neighbour = ny * width + nx
                    if (!foreground[neighbour]) {
                        edges++
                    } else if (!seen[neighbour]) {
                        seen[neighbour] = true
                        stack.addLast(neighbour)
                    }
                }
                if (edges > 0) perimeter++
            }

            regions += Region(
                pixelIndices = members.toIntArray(),
                area = members.size,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                // A pixel-counted boundary overstates the perimeter of a smooth shape by about
                // the diagonal factor; correcting it keeps circularity near 1.0 for a real disc.
                perimeter = (perimeter / sqrt(2.0)).toInt().coerceAtLeast(1),
            )
        }

        return regions
    }

    private val NEIGHBOURS = arrayOf(
        intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(0, 1),
    )
}
