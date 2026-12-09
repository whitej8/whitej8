package com.dosed.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.dosed.vision.Upright
import java.io.File

/**
 * How far clockwise this file's pixels have to be turned to be the right way up.
 *
 * Zero when there is no tag, when the tag says the picture is already upright, or when the file
 * cannot be read at all: in each of those the stored pixels are the best answer available.
 */
fun rotationOf(file: File): Int = runCatching {
    Upright.degreesFor(
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, Upright.NORMAL),
    )
}.getOrDefault(0)

/**
 * A photograph off disk, small enough to work on.
 *
 * Reference stills are taken at the largest size the camera offers, which is a 4 MB JPEG that
 * decodes to tens of megabytes of bitmap. Everything that reads one afterwards, measuring,
 * cutting in two, describing a pill, works off a 480 px check image regardless, so decoding the
 * file whole buys nothing and costs the whole allocation.
 *
 * It mattered rather than being tidiness: judging one photograph decodes every reference of every
 * medicine that shares a dose with it, so a walkthrough on a phone with eight medicines on it was
 * decoding sixteen full-resolution stills one after another. That is where the memory went, and a
 * failure in there leaves the walkthrough asking for the same medicine again with no idea why
 * (user, 2026-12-07).
 *
 * **It comes back the right way up.** The camera stores the sensor's landscape buffer and writes
 * the rotation beside it as an EXIF tag, and `BitmapFactory` hands the landscape pixels back tag
 * and all. Everything here works in the frame the person was looking at when they took the
 * photograph, so the turn happens once, here, and no caller has to know (see [Upright]).
 *
 * @return null when the file is missing or is not an image, which every caller treats as "no
 *   photograph", never as a zero or an empty one.
 */
fun decodeDownsampled(file: File, longestEdge: Int = 1_920): Bitmap? {
    if (!file.exists() || file.length() == 0L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    val options = BitmapFactory.Options().apply {
        inSampleSize = if (longest > longestEdge) longest / longestEdge else 1
    }
    val stored = runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }
        .getOrNull() ?: return null
    return turn(stored, rotationOf(file))
}

/** The same bitmap turned this far clockwise, or the same one back when there is nothing to do. */
fun turn(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees == 0) return bitmap
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }.getOrDefault(bitmap)
}
