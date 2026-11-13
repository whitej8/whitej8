package com.pillcheck.vision

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The image math the check runs on, written against plain pixel arrays.
 *
 * The spec names OpenCV for blur and colour features. These are the two things it was wanted
 * for -- Laplacian variance and a Lab histogram -- and at this size they are a few dozen lines,
 * so the app carries no native dependency and no 10 MB of ABI splits for them. MediaPipe still
 * does the heavy lifting (detector, embedder).
 */
object ImageOps {

    /** ARGB -> luminance 0..255. */
    fun toGray(pixels: IntArray): FloatArray = FloatArray(pixels.size) { i ->
        val p = pixels[i]
        0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
    }

    /**
     * Variance of the Laplacian: the standard cheap focus measure. A sharp photo has strong
     * second derivatives; a blurred one does not.
     */
    fun laplacianVariance(gray: FloatArray, width: Int, height: Int): Float {
        if (width < 3 || height < 3) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val i = row + x
                val value = (
                    -4f * gray[i] +
                        gray[i - 1] + gray[i + 1] +
                        gray[i - width] + gray[i + width]
                    ).toDouble()
                sum += value
                sumSq += value * value
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return ((sumSq / count) - mean * mean).toFloat()
    }

    data class Exposure(val mean: Float, val clippedHigh: Float, val clippedLow: Float)

    /** Glare shows up as clipped highlights; a dark palm shows up as clipped shadows. */
    fun exposure(gray: FloatArray): Exposure {
        if (gray.isEmpty()) return Exposure(0f, 0f, 0f)
        var sum = 0.0
        var high = 0
        var low = 0
        for (value in gray) {
            sum += value
            if (value >= 250f) high++
            if (value <= 8f) low++
        }
        return Exposure(
            mean = (sum / gray.size).toFloat(),
            clippedHigh = high.toFloat() / gray.size,
            clippedLow = low.toFloat() / gray.size,
        )
    }

    /**
     * Skin mask in YCbCr. Deliberately generous: it is used to find the palm region and then to
     * find what is *not* skin inside it, so a few false positives at the edges cost nothing.
     */
    fun skinMask(pixels: IntArray): BooleanArray = BooleanArray(pixels.size) { i ->
        val p = pixels[i]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val y = 0.299f * r + 0.587f * g + 0.114f * b
        val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
        val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
        y > 40f && cb in 77f..130f && cr in 133f..180f && r > g && r > b
    }

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left + 1
        val height: Int get() = bottom - top + 1
        val area: Int get() = width * height
    }

    data class Blob(
        val pixels: IntArray,
        val box: Box,
        val area: Int,
        val perimeter: Int,
    ) {
        /** 1.0 is a perfect circle; a capsule lands nearer 0.6-0.8. */
        val circularity: Float
            get() = if (perimeter <= 0) 0f else {
                (4.0 * Math.PI * area / (perimeter.toDouble() * perimeter)).toFloat()
                    .coerceIn(0f, 1f)
            }

        /** Short side over long side: 1.0 round, ~0.4 capsule. */
        val aspectRatio: Float
            get() = min(box.width, box.height).toFloat() / max(box.width, box.height).toFloat()

        override fun equals(other: Any?) = other is Blob && other.box == box && other.area == area
        override fun hashCode(): Int = box.hashCode() * 31 + area
    }

    /** Four-connected components over a boolean mask, iterative so a big blob cannot blow the stack. */
    fun connectedComponents(
        mask: BooleanArray,
        width: Int,
        height: Int,
        minArea: Int,
    ): List<Blob> {
        val visited = BooleanArray(mask.size)
        val blobs = mutableListOf<Blob>()
        val stack = IntArray(mask.size)

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var top = 0
            stack[top++] = start
            visited[start] = true
            val members = ArrayList<Int>()
            var left = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var topY = Int.MAX_VALUE
            var bottomY = Int.MIN_VALUE
            var perimeter = 0

            while (top > 0) {
                val index = stack[--top]
                members += index
                val x = index % width
                val y = index / width
                if (x < left) left = x
                if (x > right) right = x
                if (y < topY) topY = y
                if (y > bottomY) bottomY = y

                var boundary = false
                // left, right, up, down
                if (x > 0) {
                    val n = index - 1
                    if (!mask[n]) boundary = true
                    else if (!visited[n]) { visited[n] = true; stack[top++] = n }
                } else boundary = true
                if (x < width - 1) {
                    val n = index + 1
                    if (!mask[n]) boundary = true
                    else if (!visited[n]) { visited[n] = true; stack[top++] = n }
                } else boundary = true
                if (y > 0) {
                    val n = index - width
                    if (!mask[n]) boundary = true
                    else if (!visited[n]) { visited[n] = true; stack[top++] = n }
                } else boundary = true
                if (y < height - 1) {
                    val n = index + width
                    if (!mask[n]) boundary = true
                    else if (!visited[n]) { visited[n] = true; stack[top++] = n }
                } else boundary = true

                if (boundary) perimeter++
            }

            if (members.size >= minArea) {
                blobs += Blob(
                    pixels = members.toIntArray(),
                    box = Box(left, topY, right, bottomY),
                    area = members.size,
                    perimeter = perimeter,
                )
            }
        }
        return blobs.sortedByDescending { it.area }
    }

    /** sRGB -> CIE Lab (D65). */
    fun rgbToLab(r: Int, g: Int, b: Int): FloatArray {
        fun linear(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val rl = linear(r)
        val gl = linear(g)
        val bl = linear(b)
        val x = (0.4124 * rl + 0.3576 * gl + 0.1805 * bl) / 0.95047
        val y = (0.2126 * rl + 0.7152 * gl + 0.0722 * bl)
        val z = (0.0193 * rl + 0.1192 * gl + 0.9505 * bl) / 1.08883
        fun f(t: Double): Double = if (t > 0.008856) cbrt(t) else (7.787 * t) + (16.0 / 116.0)
        val fx = f(x)
        val fy = f(y)
        val fz = f(z)
        return floatArrayOf(
            (116 * fy - 16).toFloat(),
            (500 * (fx - fy)).toFloat(),
            (200 * (fy - fz)).toFloat(),
        )
    }

    const val LAB_BINS = 6
    const val LAB_HISTOGRAM_SIZE = LAB_BINS * LAB_BINS * LAB_BINS

    /**
     * Normalized Lab histogram over the given pixel indices. Lab rather than RGB because a pill
     * photographed in kitchen light and in daylight should land in the same bins.
     */
    fun labHistogram(pixels: IntArray, indices: IntArray): FloatArray {
        val histogram = FloatArray(LAB_HISTOGRAM_SIZE)
        if (indices.isEmpty()) return histogram
        for (index in indices) {
            val p = pixels[index]
            val lab = rgbToLab((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            val l = bin(lab[0], 0f, 100f)
            val a = bin(lab[1], -90f, 100f)
            val b = bin(lab[2], -110f, 95f)
            histogram[(l * LAB_BINS + a) * LAB_BINS + b] += 1f
        }
        val total = indices.size.toFloat()
        for (i in histogram.indices) histogram[i] /= total
        return histogram
    }

    private fun bin(value: Float, low: Float, high: Float): Int {
        val t = ((value - low) / (high - low) * LAB_BINS).toInt()
        return t.coerceIn(0, LAB_BINS - 1)
    }

    /** 0 identical, 1 orthogonal. */
    fun cosineDistance(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 1f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        if (normA == 0.0 || normB == 0.0) return 1f
        return (1.0 - dot / (sqrt(normA) * sqrt(normB))).toFloat().coerceIn(0f, 1f)
    }

    /** Bhattacharyya distance between two normalized histograms. 0 identical, 1 disjoint. */
    fun histogramDistance(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 1f
        var coefficient = 0.0
        for (i in a.indices) coefficient += sqrt((a[i] * b[i]).toDouble())
        return sqrt((1.0 - coefficient).coerceAtLeast(0.0)).toFloat().coerceIn(0f, 1f)
    }

    fun absDiff(a: Float, b: Float): Float = abs(a - b)
}
