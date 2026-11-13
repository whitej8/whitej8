package com.pillcheck.vision

import kotlin.math.abs

/**
 * Projective transform for the organizer fill check: a photo of an open pill organizer is never
 * square-on, so the grid is found as a quadrilateral and flattened to a rectangle before the
 * compartments are cut out of it.
 *
 * Pure maths on plain arrays, so it can be tested without a device.
 */
object Homography {

    data class Pt(val x: Float, val y: Float)

    data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
        fun points(): List<Pt> = listOf(tl, tr, br, bl)

        val widthEstimate: Float get() = (distance(tl, tr) + distance(bl, br)) / 2f
        val heightEstimate: Float get() = (distance(tl, bl) + distance(tr, br)) / 2f
    }

    fun distance(a: Pt, b: Pt): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
    }

    /**
     * The 3x3 transform taking [src] to [dst], as nine row-major values, or null if the four
     * points are degenerate. Solves the standard 8-unknown system with h22 fixed at 1.
     */
    fun compute(src: List<Pt>, dst: List<Pt>): DoubleArray? {
        if (src.size != 4 || dst.size != 4) return null
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val sx = src[i].x.toDouble()
            val sy = src[i].y.toDouble()
            val dx = dst[i].x.toDouble()
            val dy = dst[i].y.toDouble()
            a[i * 2] = doubleArrayOf(sx, sy, 1.0, 0.0, 0.0, 0.0, -dx * sx, -dx * sy, dx)
            a[i * 2 + 1] = doubleArrayOf(0.0, 0.0, 0.0, sx, sy, 1.0, -dy * sx, -dy * sy, dy)
        }
        val h = solve(a) ?: return null
        return doubleArrayOf(h[0], h[1], h[2], h[3], h[4], h[5], h[6], h[7], 1.0)
    }

    fun apply(h: DoubleArray, x: Float, y: Float): Pt {
        val w = h[6] * x + h[7] * y + h[8]
        if (abs(w) < 1e-9) return Pt(0f, 0f)
        return Pt(
            ((h[0] * x + h[1] * y + h[2]) / w).toFloat(),
            ((h[3] * x + h[4] * y + h[5]) / w).toFloat(),
        )
    }

    /**
     * Flatten [quad] out of [pixels] into an [outWidth] x [outHeight] rectangle, sampling with
     * bilinear interpolation because the per-compartment colour check depends on it.
     */
    fun warp(
        pixels: IntArray,
        width: Int,
        height: Int,
        quad: Quad,
        outWidth: Int,
        outHeight: Int,
    ): IntArray? {
        val destination = listOf(
            Pt(0f, 0f),
            Pt((outWidth - 1).toFloat(), 0f),
            Pt((outWidth - 1).toFloat(), (outHeight - 1).toFloat()),
            Pt(0f, (outHeight - 1).toFloat()),
        )
        // Inverse map: for each output pixel, find where it came from.
        val inverse = compute(destination, quad.points()) ?: return null
        val out = IntArray(outWidth * outHeight)
        for (y in 0 until outHeight) {
            for (x in 0 until outWidth) {
                val source = apply(inverse, x.toFloat(), y.toFloat())
                out[y * outWidth + x] = sampleBilinear(pixels, width, height, source.x, source.y)
            }
        }
        return out
    }

    private fun sampleBilinear(
        pixels: IntArray,
        width: Int,
        height: Int,
        fx: Float,
        fy: Float,
    ): Int {
        val x = fx.coerceIn(0f, (width - 1).toFloat())
        val y = fy.coerceIn(0f, (height - 1).toFloat())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val tx = x - x0
        val ty = y - y0

        fun at(px: Int, py: Int) = pixels[py * width + px]
        val p00 = at(x0, y0)
        val p10 = at(x1, y0)
        val p01 = at(x0, y1)
        val p11 = at(x1, y1)

        fun channel(shift: Int): Int {
            val c00 = (p00 shr shift) and 0xFF
            val c10 = (p10 shr shift) and 0xFF
            val c01 = (p01 shr shift) and 0xFF
            val c11 = (p11 shr shift) and 0xFF
            val top = c00 + (c10 - c00) * tx
            val bottom = c01 + (c11 - c01) * tx
            return (top + (bottom - top) * ty).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Gaussian elimination with partial pivoting. Returns null for a singular system. */
    private fun solve(matrix: Array<DoubleArray>): DoubleArray? {
        val n = matrix.size
        for (column in 0 until n) {
            var pivot = column
            for (row in column + 1 until n) {
                if (abs(matrix[row][column]) > abs(matrix[pivot][column])) pivot = row
            }
            if (abs(matrix[pivot][column]) < 1e-12) return null
            val swap = matrix[column]
            matrix[column] = matrix[pivot]
            matrix[pivot] = swap

            for (row in 0 until n) {
                if (row == column) continue
                val factor = matrix[row][column] / matrix[column][column]
                if (factor == 0.0) continue
                for (k in column until n + 1) {
                    matrix[row][k] -= factor * matrix[column][k]
                }
            }
        }
        return DoubleArray(n) { matrix[it][n] / matrix[it][it] }
    }
}
