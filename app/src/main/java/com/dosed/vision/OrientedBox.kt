package com.dosed.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The smallest rectangle round a region, at whatever angle that rectangle happens to be.
 *
 * A bounding box is axis-aligned, so it only describes a shape that is square to the frame. A
 * card photographed on a chair is not: at twenty degrees, a bank card's axis-aligned box is half
 * as big again as the card, its sides come out at the wrong ratio and the card fills barely half
 * of it. [CardScale] tested exactly those two numbers, so a card lying at a natural angle was not
 * a card, the gate waited for one forever and the shutter never fired (user, 2026-12-04).
 *
 * Convex hull by monotone chain, then rotating calipers: for a convex polygon the minimum-area
 * rectangle always has one side flush with one of its edges, so trying each edge in turn is the
 * whole algorithm.
 */
object OrientedBox {

    /**
     * @param longSide the longer side of the rectangle, in pixels
     * @param shortSide the shorter one
     * @param fill how much of the rectangle the region's **outline** occupies, 0 to 1
     *
     * Fill is measured on the convex hull and not on the lit pixels, because a bank card is not
     * a solid block of colour: the PayPal card in the first real frame has a dark logo and a dark
     * strip across it, which are below the foreground threshold and leave holes. Measured on the
     * pixels it filled 0.81 of its own rectangle and was rejected as not flat; measured on its
     * outline it is a rectangle, which is the thing actually being asked about. A disc still
     * fills only π/4 of its rectangle, so a pill is still not a card (user, 2026-12-04).
     */
    data class Box(val longSide: Double, val shortSide: Double, val fill: Double) {
        /** Short over long: 0.63 for a bank card, 1.0 for a disc, whatever its angle. */
        val aspect: Double get() = if (longSide <= 0.0) 0.0 else shortSide / longSide
    }

    fun of(region: Segmenter.Region): Box? {
        val width = region.frameWidth
        if (width <= 0 || region.area <= 0) return null

        // The hull of the corners of each pixel, so a one-pixel-wide region still has an area.
        val points = ArrayList<DoubleArray>(region.area * 2)
        for (index in region.pixelIndices) {
            val x = (index % width).toDouble()
            val y = (index / width).toDouble()
            points.add(doubleArrayOf(x, y))
            points.add(doubleArrayOf(x + 1.0, y + 1.0))
        }
        val hull = hullOf(points) ?: return null

        val hullArea = areaOf(hull)
        var best: Box? = null
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val edgeX = b[0] - a[0]
            val edgeY = b[1] - a[1]
            val length = kotlin.math.sqrt(edgeX * edgeX + edgeY * edgeY)
            if (length <= 0.0) continue
            val ux = edgeX / length
            val uy = edgeY / length

            var minAlong = Double.MAX_VALUE
            var maxAlong = -Double.MAX_VALUE
            var minAcross = Double.MAX_VALUE
            var maxAcross = -Double.MAX_VALUE
            for (point in hull) {
                val along = point[0] * ux + point[1] * uy
                val across = -point[0] * uy + point[1] * ux
                minAlong = min(minAlong, along)
                maxAlong = max(maxAlong, along)
                minAcross = min(minAcross, across)
                maxAcross = max(maxAcross, across)
            }
            val sideA = maxAlong - minAlong
            val sideB = maxAcross - minAcross
            if (sideA <= 0.0 || sideB <= 0.0) continue
            if (best == null || sideA * sideB < best.longSide * best.shortSide) {
                best = Box(
                    longSide = max(sideA, sideB),
                    shortSide = min(sideA, sideB),
                    fill = (hullArea / (sideA * sideB)).coerceIn(0.0, 1.0),
                )
            }
        }
        return best
    }

    /**
     * The convex hull round a region, as a polygon, for asking what lies inside it.
     *
     * Used to tell what is **on** the card from what is beside it. The card's own printing, its
     * chip and the shine along it are separate pieces lying inside its outline, and each of them
     * is pill-sized: on the second real frame the chip and part of the printing were counted as
     * two more pills (user, 2026-12-04). An axis-aligned box cannot answer this, because a card
     * lying at an angle has the pill beside it inside that box as well.
     */
    fun outline(region: Segmenter.Region): List<DoubleArray>? {
        val width = region.frameWidth
        if (width <= 0 || region.area <= 0) return null
        val points = ArrayList<DoubleArray>(region.area * 2)
        for (index in region.pixelIndices) {
            val x = (index % width).toDouble()
            val y = (index / width).toDouble()
            points.add(doubleArrayOf(x, y))
            points.add(doubleArrayOf(x + 1.0, y + 1.0))
        }
        return hullOf(points)
    }

    /** Whether a point is inside a convex outline from [outline]. On the edge counts as inside. */
    fun contains(outline: List<DoubleArray>, x: Double, y: Double): Boolean {
        var positive = false
        var negative = false
        for (i in outline.indices) {
            val a = outline[i]
            val b = outline[(i + 1) % outline.size]
            val side = (b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0])
            if (side > 0.0) positive = true
            if (side < 0.0) negative = true
            if (positive && negative) return false
        }
        return true
    }

    /** Andrew's monotone chain. Null when the points are collinear or too few. */
    private fun hullOf(points: List<DoubleArray>): List<DoubleArray>? {
        if (points.size < 3) return null
        val sorted = points.sortedWith(compareBy({ it[0] }, { it[1] }))

        val lower = ArrayList<DoubleArray>()
        for (point in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], point) <= 0.0) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(point)
        }
        val upper = ArrayList<DoubleArray>()
        for (point in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], point) <= 0.0) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(point)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        val hull = lower + upper
        return if (hull.size < 3) null else hull
    }

    /**
     * The area of the convex hull round one or more regions' pixels together.
     *
     * Two pieces of one pill nearly fill their shared hull; two separate pills leave most of
     * theirs empty. That is the comparison [Segmenter] uses to tell a tablet broken in two by its
     * own score line from two tablets lying side by side.
     */
    fun hullArea(vararg regions: Segmenter.Region): Double {
        val points = ArrayList<DoubleArray>()
        for (region in regions) {
            val width = region.frameWidth
            if (width <= 0) return 0.0
            for (index in region.pixelIndices) {
                val x = (index % width).toDouble()
                val y = (index / width).toDouble()
                points.add(doubleArrayOf(x, y))
                points.add(doubleArrayOf(x + 1.0, y + 1.0))
            }
        }
        val hull = hullOf(points) ?: return 0.0
        return areaOf(hull)
    }

    /** Shoelace. The hull is in order, so this is its area. */
    private fun areaOf(hull: List<DoubleArray>): Double {
        var total = 0.0
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            total += a[0] * b[1] - b[0] * a[1]
        }
        return abs(total) / 2.0
    }

    private fun cross(o: DoubleArray, a: DoubleArray, b: DoubleArray): Double =
        (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    /** How far two aspect ratios are apart, for the callers that only want the comparison. */
    fun aspectDistance(box: Box, aspect: Double): Double = abs(box.aspect - aspect)
}
