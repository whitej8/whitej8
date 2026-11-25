package com.dosed.vision

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * An image as plain numbers: no Android, no bitmap, no camera.
 *
 * Everything the check does happens on one of these, which is what lets the whole pipeline be
 * tested against a photo corpus on a laptop rather than guessed at on a phone. That is the lesson
 * the previous build is made of: its thresholds were never validated because the only way to run
 * them was to hold the phone.
 */
class Pixels(
    val width: Int,
    val height: Int,
    /** ARGB_8888, row major, as `Bitmap.getPixels` hands it over. */
    val argb: IntArray,
) {
    val size: Int get() = width * height

    init {
        require(argb.size >= size) { "expected $size pixels, got ${argb.size}" }
    }

    fun red(index: Int): Int = (argb[index] shr 16) and 0xFF
    fun green(index: Int): Int = (argb[index] shr 8) and 0xFF
    fun blue(index: Int): Int = argb[index] and 0xFF

    fun indexOf(x: Int, y: Int): Int = y * width + x

    /** Rec. 709 luma, which is what "too dark to find anything" is measured in. */
    fun luma(index: Int): Double =
        0.2126 * red(index) + 0.7152 * green(index) + 0.0722 * blue(index)
}

/** A colour in CIE Lab, where a difference between two colours means something perceptual. */
data class Lab(val l: Double, val a: Double, val b: Double) {

    /** CIE76, which is enough to tell a pill from a countertop and cheap enough to run per pixel. */
    fun distanceTo(other: Lab): Double = sqrt(
        (l - other.l).pow(2) + (a - other.a).pow(2) + (b - other.b).pow(2),
    )

    companion object {
        private const val WHITE_X = 95.047
        private const val WHITE_Y = 100.0
        private const val WHITE_Z = 108.883

        fun ofRgb(red: Int, green: Int, blue: Int): Lab {
            val r = pivotRgb(red / 255.0)
            val g = pivotRgb(green / 255.0)
            val b = pivotRgb(blue / 255.0)

            val x = (r * 0.4124 + g * 0.3576 + b * 0.1805) * 100.0
            val y = (r * 0.2126 + g * 0.7152 + b * 0.0722) * 100.0
            val z = (r * 0.0193 + g * 0.1192 + b * 0.9505) * 100.0

            val fx = pivotXyz(x / WHITE_X)
            val fy = pivotXyz(y / WHITE_Y)
            val fz = pivotXyz(z / WHITE_Z)

            return Lab(
                l = (116.0 * fy) - 16.0,
                a = 500.0 * (fx - fy),
                b = 200.0 * (fy - fz),
            )
        }

        private fun pivotRgb(channel: Double): Double =
            if (channel > 0.04045) ((channel + 0.055) / 1.055).pow(2.4) else channel / 12.92

        private fun pivotXyz(value: Double): Double =
            if (value > 0.008856) cbrt(value) else (7.787 * value) + (16.0 / 116.0)
    }
}

/** Lab for every pixel, computed once because every later step wants it. */
class LabImage(val pixels: Pixels) {
    val l = DoubleArray(pixels.size)
    val a = DoubleArray(pixels.size)
    val b = DoubleArray(pixels.size)

    init {
        for (index in 0 until pixels.size) {
            val lab = Lab.ofRgb(pixels.red(index), pixels.green(index), pixels.blue(index))
            l[index] = lab.l
            a[index] = lab.a
            b[index] = lab.b
        }
    }

    fun at(index: Int): Lab = Lab(l[index], a[index], b[index])
}
