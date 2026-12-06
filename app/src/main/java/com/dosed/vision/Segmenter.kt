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

    /**
     * How far from the background colour a pixel has to be to be part of something, at least.
     *
     * A floor now, not the answer: see [foregroundDelta]. On a plain surface the real threshold
     * lands above this anyway, so nothing that worked before behaves differently.
     */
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

    /** One bin per unit of Lab distance, which covers everything a camera produces. */
    private const val DELTA_BINS = 128

    /**
     * How much of their shared outline two pieces have to fill to be one object broken in two.
     *
     * A printed or scored tablet has markings dark enough to read as background, so the pill
     * comes back with a hole in it, or in two halves either side of its score line. Two halves of
     * one disc fill about 0.90 of the disc they came from; two tablets lying as close as anybody
     * puts them fill about 0.84 of the envelope round the pair, because the hull of two discs
     * carries two empty wedges. Unvalidated, like every other number here: it separates the cases
     * that have been measured and wants a corpus of real photographs (user, 2026-12-04).
     *
     * It matters at dose time, not only in setup: a scored tablet counted twice is a dose that
     * fails every day for a reason nobody can see.
     */
    const val BROKEN_PILL_FILL = 0.88

    /** Only pieces nearer than this, relative to the smaller one's long side, are considered. */
    private const val BROKEN_PILL_GAP = 0.25

    /** Above this much of the frame, the split is wrong and is tried again on what is left. */
    const val MAXIMUM_FOREGROUND_FRACTION = 0.30
    private const val EXTRA_PASSES = 3

    data class Region(
        val pixelIndices: IntArray,
        val area: Int,
        /** The width of the frame the indices are in, so a pixel can be turned back into a point. */
        val frameWidth: Int = 0,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val perimeter: Int,
        /**
         * True when this region is one of several reported for a single blob of touching pills.
         *
         * Its bounding box is the whole blob's, so its width and height are not one pill's. The
         * count is still worth having; a measurement is not, and [SizeCheck] skips these.
         */
        val split: Boolean = false,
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
     * How far from the background a pixel has to be **in this frame**.
     *
     * A fixed 18 assumed the surface was plain. A real one is not: a photograph of a tablet and a
     * card on a dark leather chair put **68% of the frame** over that threshold, because leather
     * is textured and lit unevenly, and the whole chair, the card and the pill came back as one
     * connected blob covering two thirds of the picture. It was then thrown away for being larger
     * than a quarter of the frame, so the segmenter found nothing at all and the camera waited for
     * a pill that was lying right in front of it (user, 2026-12-04).
     *
     * So the split is found in the frame rather than assumed: Otsu's method over the histogram of
     * distances from the background colour, which is the threshold that best separates the two
     * groups of pixels that are actually there. [BACKGROUND_DELTA_E] is the floor, so a frame with
     * nothing in it cannot produce a hair-trigger threshold.
     */
    fun foregroundDelta(lab: LabImage, backgroundColour: Lab): Double {
        val pixels = lab.pixels
        if (pixels.size <= 0) return BACKGROUND_DELTA_E
        val histogram = IntArray(DELTA_BINS)
        for (index in 0 until pixels.size) {
            val delta = lab.at(index).distanceTo(backgroundColour)
            histogram[delta.toInt().coerceIn(0, DELTA_BINS - 1)]++
        }
        var delta = max(BACKGROUND_DELTA_E, otsu(histogram, pixels.size))
        var above = countAbove(histogram, delta)
        var passes = 0
        // What is being photographed is a minority of the picture. When the split leaves a third
        // of the frame as foreground, it has separated the lit part of the surface from the dark
        // part rather than the objects from the surface, so it splits what is left again. On the
        // leather chair this is the difference between one blob of card-and-sofa and a card.
        while (above > pixels.size * MAXIMUM_FOREGROUND_FRACTION && passes < EXTRA_PASSES) {
            val tail = IntArray(DELTA_BINS)
            for (value in delta.toInt() until DELTA_BINS) tail[value] = histogram[value]
            val next = otsu(tail, above)
            if (next <= delta) break
            delta = next
            above = countAbove(histogram, delta)
            passes++
        }
        return delta
    }

    private fun countAbove(histogram: IntArray, delta: Double): Int {
        var count = 0
        for (value in delta.toInt().coerceIn(0, DELTA_BINS - 1) until DELTA_BINS) {
            count += histogram[value]
        }
        return count
    }

    /** The threshold that maximises the variance between the two sides of it. */
    private fun otsu(histogram: IntArray, total: Int): Double {
        var sum = 0.0
        for (value in histogram.indices) sum += value * histogram[value].toDouble()

        var sumBelow = 0.0
        var countBelow = 0
        var best = 0.0
        var bestValue = 0.0
        for (value in histogram.indices) {
            countBelow += histogram[value]
            if (countBelow == 0) continue
            val countAbove = total - countBelow
            if (countAbove <= 0) break
            sumBelow += value * histogram[value].toDouble()
            val meanBelow = sumBelow / countBelow
            val meanAbove = (sum - sumBelow) / countAbove
            val gap = meanBelow - meanAbove
            val between = countBelow.toDouble() * countAbove * gap * gap
            if (between > best) {
                best = between
                bestValue = value + 1.0
            }
        }
        return bestValue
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
        val delta = foregroundDelta(lab, backgroundColour)
        val foreground = BooleanArray(pixels.size)
        for (index in 0 until pixels.size) {
            foreground[index] = lab.at(index).distanceTo(backgroundColour) >= delta
        }

        val found = joinBrokenPills(connectedComponents(foreground, pixels.width, pixels.height))
        val minimum = (pixels.size * MINIMUM_AREA_FRACTION).toInt().coerceAtLeast(12)
        val maximum = (pixels.size * MAXIMUM_AREA_FRACTION).toInt()

        val kept = found.filter { it.area in minimum..maximum && it.aspect >= MINIMUM_ASPECT }
        return kept.flatMap { region -> splitIfTouching(region, kept, expectedCount) }
    }

    /**
     * Pieces of one pill, put back together.
     *
     * The threshold that separates pill from surface is found per frame, and it lands above the
     * printing on a tablet: a black imprint on a white pill is further from white than it is from
     * the dark surface the pill is on. So the pill arrives with its markings missing, which is a
     * hole when the printing is in the middle of the face and two separate pieces when a score
     * line runs across it. Both are wrong in ways that matter: the shape is no longer the pill's,
     * and a scored tablet counts as two pills.
     *
     * Pieces are joined when they nearly fill the outline round the pair, which is what pieces of
     * one object do and what two objects lying beside each other do not. See [BROKEN_PILL_FILL].
     */
    private fun joinBrokenPills(found: List<Region>): List<Region> {
        if (found.size < 2) return found
        val current = found.toMutableList()

        var joined = true
        while (joined) {
            joined = false
            pairs@ for (i in current.indices) {
                for (j in i + 1 until current.size) {
                    val a = current[i]
                    val b = current[j]
                    if (!worthPairing(a, b)) continue
                    val together = OrientedBox.hullArea(a, b)
                    if (together <= 0.0) continue
                    val apart = OrientedBox.hullArea(a) + OrientedBox.hullArea(b)
                    if (apart / together < BROKEN_PILL_FILL) continue
                    current[i] = join(a, b)
                    current.removeAt(j)
                    joined = true
                    break@pairs
                }
            }
        }
        return current
    }

    /** A cheap guard, so the hulls are only built for pieces that could be one pill. */
    private fun worthPairing(a: Region, b: Region): Boolean {
        // The card is not a broken pill. Its printing and the highlights along it are separate
        // pieces lying inside its outline, so they pass the outline test every time, and taking
        // them in tilts the card's own rectangle until it no longer measures as a card: on the
        // first real frame the card then counted as a pill. A flat rectangle is a thing in its
        // own right and is left exactly as it was found.
        if (CardScale.looksLikeACard(a) || CardScale.looksLikeACard(b)) return false

        val gapX = max(0, max(a.left - b.right, b.left - a.right))
        val gapY = max(0, max(a.top - b.bottom, b.top - a.bottom))
        val near = min(a.longSide, b.longSide) * BROKEN_PILL_GAP
        return gapX <= near && gapY <= near
    }

    private fun join(a: Region, b: Region): Region {
        val members = a.pixelIndices + b.pixelIndices
        val width = max(a.frameWidth, b.frameWidth)
        val inside = members.toHashSet()
        var perimeter = 0
        for (index in members) {
            val x = index % width
            val y = index / width
            val edge = NEIGHBOURS.any { offset ->
                val nx = x + offset[0]
                val ny = y + offset[1]
                nx < 0 || ny < 0 || nx >= width || (ny * width + nx) !in inside
            }
            if (edge) perimeter++
        }
        return Region(
            pixelIndices = members,
            area = members.size,
            frameWidth = width,
            left = min(a.left, b.left),
            top = min(a.top, b.top),
            right = max(a.right, b.right),
            bottom = max(a.bottom, b.bottom),
            perimeter = (perimeter / sqrt(2.0)).toInt().coerceAtLeast(1),
        )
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
        return List(pieces) { region.copy(area = region.area / pieces, split = true) }
    }

    /**
     * Every connected run of foreground pixels, with no size or shape filtering at all.
     *
     * Exposed because [CardScale] looks for something this one deliberately throws away: a card
     * is far larger than [MAXIMUM_AREA_FRACTION] allows, since that cap exists to reject the
     * hand behind the pills.
     */
    internal fun components(
        foreground: BooleanArray,
        width: Int,
        height: Int,
    ): List<Region> = connectedComponents(foreground, width, height)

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
                frameWidth = width,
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
