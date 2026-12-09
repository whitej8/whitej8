package com.dosed.vision

/**
 * Which way up a photograph's pixels are, against which way up it was taken.
 *
 * **A phone does not turn the picture round; it writes down which way it was held.** The camera
 * saves the sensor's own landscape buffer and sets an EXIF orientation tag beside it, and every
 * viewer turns the picture at the moment it shows it. `BitmapFactory` is not a viewer: it hands
 * back the landscape pixels exactly as stored, tag ignored.
 *
 * That is how the guide came apart (moto G, 2026-12-09). The camera's own gate reads frames
 * straight off the sensor and already accounts for the rotation, so it found the card in its box
 * and fired. The photograph then went to disk as 4096 x 3072 landscape with orientation 6
 * beside it, and the measuring read it back as a landscape frame and laid the portrait guide
 * over it. The card box landed somewhere across the middle of the picture, where there was no
 * card, every single time, and the app told the person to lay their card flat while they were
 * looking at it already lying flat and filling the box.
 *
 * Nothing downstream should ever have to think about this, so [decodeDownsampled] now turns the
 * pixels and everything from there on is the right way up. The one thing that still needs the
 * mapping is cutting a piece out of the original file, because a region decoder reads the stored
 * landscape buffer: [rawBox] says where an upright rectangle lives in there.
 */
object Upright {

    // The EXIF orientation values, named. Only rotations appear here: the mirrored ones (2, 4,
    // 5, 7) come from front cameras and mirroring apps, and a pill photographed in a mirror is
    // not a case this app has.
    const val NORMAL = 1
    const val ROTATE_180 = 3
    const val ROTATE_90 = 6
    const val ROTATE_270 = 8

    /** How far clockwise the stored pixels have to be turned to be the right way up. */
    fun degreesFor(orientation: Int): Int = when (orientation) {
        ROTATE_90 -> 90
        ROTATE_180 -> 180
        ROTATE_270 -> 270
        else -> 0
    }

    /** The size the picture is once it is the right way up. */
    fun sizeOf(rawWidth: Int, rawHeight: Int, degrees: Int): Pair<Int, Int> =
        if (degrees == 90 || degrees == 270) rawHeight to rawWidth else rawWidth to rawHeight

    /**
     * Where an upright rectangle sits in the stored pixels.
     *
     * Inclusive of its edges at both ends, like [Guide.Box] everywhere else.
     */
    fun rawBox(box: Guide.Box, rawWidth: Int, rawHeight: Int, degrees: Int): Guide.Box =
        when (degrees) {
            // Turning the stored pixels 90 clockwise puts stored (x, y) at upright
            // (rawHeight - 1 - y, x), so going back, across becomes down and down becomes
            // across and backwards.
            90 -> Guide.Box(
                left = box.top,
                top = rawHeight - 1 - box.right,
                right = box.bottom,
                bottom = rawHeight - 1 - box.left,
            )
            180 -> Guide.Box(
                left = rawWidth - 1 - box.right,
                top = rawHeight - 1 - box.bottom,
                right = rawWidth - 1 - box.left,
                bottom = rawHeight - 1 - box.top,
            )
            270 -> Guide.Box(
                left = rawWidth - 1 - box.bottom,
                top = box.left,
                right = rawWidth - 1 - box.top,
                bottom = box.right,
            )
            else -> box
        }
}
