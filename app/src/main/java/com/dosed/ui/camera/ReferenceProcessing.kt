package com.dosed.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.dosed.trace
import com.dosed.traceWarn
import com.dosed.ui.dose.toPixels
import com.dosed.vision.FaceCheck
import com.dosed.vision.Guide
import com.dosed.vision.Lab
import com.dosed.vision.LabImage
import com.dosed.vision.OrientedBox
import com.dosed.vision.Segmenter
import com.dosed.vision.Upright
import com.dosed.vision.Shape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * What the photograph was examined for, said out loud as it happens.
 *
 * All of this work used to happen before the shutter, on every frame, deciding whether the frame
 * was worth taking. It is the same work either way, and doing it thirty times a second to answer
 * a question the person can answer by looking is pure waste (user, 2026-12-07): it ran the phone
 * hot, allocated about 200 MB a second, and said nothing the person could not see.
 *
 * So it runs once, on the photograph that was actually taken, and the screen shows the search
 * going by. The person sees what the app can and cannot see in the photograph they just took,
 * which is the one moment that knowledge is worth anything, because the alternative to a working
 * photograph is retaking it on the spot.
 */
data class Line(val text: String, val state: State) {
    enum class State { LOOKING, FOUND, FAILED }
}

/** One measured thing about the medicine, for the person to check on the confirmation screen. */
data class Detail(val label: String, val value: String)

/**
 * The pill, measured, and how many of its faces this photograph yielded.
 *
 * @param widthMm the pill across its narrow axis. Null only on a photograph that failed, and a
 *   failed photograph is never stored: a reference with no size cannot be size checked, and size
 *   is the only thing separating two strengths of one tablet (user, 2026-12-07).
 * @param sides 0, 1 or 2. Two means both boxes had something in them and the photograph has been
 *   cut into a front and a back. One is kept rather than refused: the photograph is good, the
 *   person simply had one tablet to put down, and the confirmation screen asks for the other
 *   side before it moves on (user, 2026-12-08).
 * @param details what was measured, in the person's units, for the confirmation screen. A wrong
 *   measurement is obvious to somebody holding the tablet, and this is the one moment it can be
 *   caught before it goes on to decide real doses.
 * @param failure what is wrong with the photograph, in the person's words, when it cannot be
 *   used at all. Null when it can.
 * @param rulerMissing true when what it could not find was the card in its box.
 */
data class Measured(
    val widthMm: Double? = null,
    val lengthMm: Double? = null,
    val sides: Int = 0,
    val details: List<Detail> = emptyList(),
    val failure: String? = null,
    val rulerMissing: Boolean = false,
)

private const val JPEG_QUALITY = 90

/** How much of the medication box is kept round a face when the photograph is cut in two. */
private const val BOX_MARGIN = 0.08

/**
 * Everything done to one reference photograph, with the report going out as it goes.
 *
 * **The scale is not measured any more.** The card filled the box the camera drew, so the frame
 * is a known number of millimetres across before anything is read off it ([Guide]). What used to
 * happen here was a search for a disc or a rectangle, and on a wooden table it failed, or worse,
 * found something and measured it as the reference (user, 2026-12-07). The search that remains
 * is a check that the card is where the person was asked to put it.
 *
 * **The medicines are only looked for where they were asked for.** Two boxes, one face up and
 * one face down. Everything outside them is ignored, which is what makes the surface knowable:
 * the band round the card's box is surface by construction, so its colour is sampled rather than
 * inferred, and a pixel is part of a medicine when it is far enough from that colour. No
 * threshold is chosen from the picture, which is the step that kept failing on wood grain.
 *
 * @param front the photograph as taken, which is also where the front face ends up.
 * @param back where the second face goes when both boxes had something in them.
 * @param item the medicine named, for the report: "folic acid 1 mg".
 */
suspend fun process(
    front: File,
    back: File?,
    item: String,
    say: (List<Line>) -> Unit,
): Measured = withContext(Dispatchers.Default) {
    val lines = mutableListOf<Line>()

    fun looking(text: String) {
        lines += Line(text, Line.State.LOOKING)
        say(lines.toList())
    }

    fun settle(state: Line.State, text: String? = null) {
        val last = lines.removeAt(lines.lastIndex)
        lines += Line(text ?: last.text, state)
        say(lines.toList())
    }

    val started = System.currentTimeMillis()
    trace("process: start ${front.name} ${front.length()} bytes")

    looking("Reading the photo")
    val bitmap = decodeDownsampled(front)
    if (bitmap == null) {
        traceWarn("process: could not decode ${front.absolutePath}")
        settle(Line.State.FAILED, "That photo could not be read.")
        return@withContext Measured(failure = "That photo could not be read. Take it again.")
    }
    val lab = LabImage(bitmap.toPixels())
    val pixels = lab.pixels
    val layout = Guide.layout(pixels.width, pixels.height)
    settle(Line.State.FOUND, "Photo read")
    trace(
        "process: decoded ${bitmap.width}x${bitmap.height}, read at " +
            "${pixels.width}x${pixels.height} in ${System.currentTimeMillis() - started} ms",
    )

    // ---------------------------------------------------------------- the card
    looking("Finding card")
    val fit = Guide.Fit.check(layout.card, pixels.width, pixels.height) { x, y ->
        pixels.luma(pixels.indexOf(x, y))
    }
    if (fit == Guide.Fit.Verdict.NOT_FOUND) {
        // Without the card in its box there is no scale, and a reference with no size can never
        // be size checked: 150 mg and 100 mg of one tablet are the same colour, the same shape
        // and the same markings, and size is the whole of what tells them apart. It used to be
        // stored anyway, quietly, and the first anyone knew of it was the medicine's own screen
        // saying the size was not there (user, 2026-12-07).
        traceWarn("process: no card edge in its box, photo rejected")
        settle(Line.State.FAILED, "I could not find your card")
        bitmap.recycle()
        return@withContext Measured(
            rulerMissing = true,
            failure = "I could not find your card in its box. Everything I know about size " +
                "comes from that card. Lay it flat so it fills the box, on a surface that is a " +
                "different shade from the card itself.",
        )
    }
    val scale = Guide.mmPerPixel(pixels.width)
    settle(Line.State.FOUND, "Card found")
    trace("process: card $fit, ${"%.4f".format(scale)} mm per pixel")

    // ---------------------------------------------------------------- the surface
    val surface = Guide.surfaceOf(lab, layout)
    trace(
        "process: surface L=${"%.1f".format(surface.l)} a=${"%.1f".format(surface.a)} " +
            "b=${"%.1f".format(surface.b)}",
    )

    // ---------------------------------------------------------------- the medicines
    looking("Capturing medications")
    val searchStarted = System.currentTimeMillis()
    val faceUp = Guide.medicinesIn(lab, layout.faceUp, surface).firstOrNull()
    val faceDown = Guide.medicinesIn(lab, layout.faceDown, surface).firstOrNull()
    trace(
        "process: faceUp=${faceUp?.let { "${it.width}x${it.height}" } ?: "none"} " +
            "faceDown=${faceDown?.let { "${it.width}x${it.height}" } ?: "none"} in " +
            "${System.currentTimeMillis() - searchStarted} ms",
    )

    val found = listOfNotNull(faceUp, faceDown)
    if (found.isEmpty()) {
        settle(Line.State.FAILED, "I could not find the $item")
        bitmap.recycle()
        return@withContext Measured(
            failure = "I could not pick the $item out from what it is lying on. Try a surface " +
                "of one colour, with a matte finish, darker than the medicine itself.",
        )
    }

    settle(
        Line.State.FOUND,
        if (found.size == 2) "$item found, both sides" else "$item found, 1 side",
    )

    // The face that was measured is the one in the face-up box where there is one, because that
    // is the side with the printing on it and the side the details below describe.
    val measuredRegion = faceUp ?: faceDown!!

    // **What is kept is the pill, never the whole photograph.** A reference is a picture of a
    // medicine, and a frame with a bank card across the bottom of it is a picture of a bank card
    // as well (user, 2026-12-09). It is also what the person is shown to confirm, so they would
    // be confirming a photograph of their kitchen table. Both sides go to two files when both
    // boxes held something and there is a second file to put one in; otherwise the one that was
    // found goes to the one file, and the card goes in neither.
    val pieces = if (faceUp != null && faceDown != null && back != null) {
        listOf(layout.faceUp to front, layout.faceDown to back)
    } else {
        listOf((if (faceUp != null) layout.faceUp else layout.faceDown) to front)
    }
    looking(if (pieces.size == 2) "Saving both sides of $item" else "Saving $item")
    val written = runCatching { cut(front, pixels.width, pieces) }
        .onFailure { traceWarn("process: could not cut the photo to the boxes", it) }
        .getOrDefault(0)
    val sides = if (written == 2) 2 else 1
    settle(
        Line.State.FOUND,
        if (sides == 2) "Both sides of $item saved" else "$item saved, 1 side",
    )

    looking("Checking size and color")
    val details = detailsOf(lab, measuredRegion, scale)
    settle(Line.State.FOUND, "$item measured")

    val box = OrientedBox.of(measuredRegion)
    val length = (box?.longSide ?: measuredRegion.longSide.toDouble()) * scale
    val width = (box?.shortSide ?: measuredRegion.shortSide.toDouble()) * scale

    lines += Line("$item ready", Line.State.FOUND)
    say(lines.toList())
    trace(
        "process: done in ${System.currentTimeMillis() - started} ms, sides=$sides, " +
            "${"%.1f".format(length)} x ${"%.1f".format(width)} mm",
    )
    bitmap.recycle()
    Measured(widthMm = width, lengthMm = length, sides = sides, details = details)
}

/**
 * What was measured, in the person's units.
 *
 * This is where the app shows its working. A size that is plainly wrong is obvious to somebody
 * holding the tablet, and catching it here costs one retake; not catching it means a wrong size
 * deciding every dose of that medicine from now on (user, 2026-12-08).
 */
private fun detailsOf(
    lab: LabImage,
    region: Segmenter.Region,
    scale: Double,
): List<Detail> {
    val box = OrientedBox.of(region)
    val length = (box?.longSide ?: region.longSide.toDouble()) * scale
    val width = (box?.shortSide ?: region.shortSide.toDouble()) * scale
    val aspect = box?.aspect ?: region.aspect
    val marking = FaceCheck.marking(lab, region)

    val kind = when (Shape.kindOf(aspect)) {
        Shape.Kind.ROUND -> "round"
        Shape.Kind.OVAL -> "oval"
        Shape.Kind.OBLONG -> "oblong"
    }
    return listOf(
        Detail("Shape", if (marking >= FaceCheck.MARKED) "$kind, marked" else kind),
        Detail("Size", "${"%.1f".format(length)} x ${"%.1f".format(width)} mm"),
        Detail("Color", colourOf(lab, region)),
        Detail(
            "Imprint",
            if (marking >= FaceCheck.MARKED) "readable on this side" else "none I can see",
        ),
    )
}

/** The medicine's colour, named the way a person would name it. */
private fun colourOf(lab: LabImage, region: Segmenter.Region): String {
    var l = 0.0
    var a = 0.0
    var b = 0.0
    for (index in region.pixelIndices) {
        l += lab.l[index]
        a += lab.a[index]
        b += lab.b[index]
    }
    val count = region.pixelIndices.size.coerceAtLeast(1)
    return name(Lab(l / count, a / count, b / count))
}

/**
 * A Lab colour as a word.
 *
 * Saturation first, because a tablet with almost none of it is white or grey however its hue
 * came out, and the hue of a near-grey pixel is noise. Hue after that, in the six names a person
 * would actually use for a medicine.
 */
private fun name(colour: Lab): String {
    val chroma = sqrt(colour.a * colour.a + colour.b * colour.b)
    val light = colour.l
    if (chroma < 8.0) {
        return when {
            light >= 80 -> "white"
            light >= 62 -> "off-white"
            light >= 40 -> "grey"
            else -> "dark grey"
        }
    }
    val hue = Math.toDegrees(atan2(colour.b, colour.a)).let { if (it < 0) it + 360 else it }
    val shade = when {
        light >= 72 -> "pale "
        light <= 38 -> "dark "
        else -> ""
    }
    val word = when {
        hue < 20 || hue >= 340 -> "pink"
        hue < 45 -> if (light < 55) "brown" else "peach"
        hue < 70 -> "orange"
        hue < 105 -> "yellow"
        hue < 165 -> "green"
        hue < 255 -> "blue"
        hue < 300 -> "purple"
        else -> "pink"
    }
    return shade + word
}

/**
 * The boxes, cut out of the photograph at full size and written over the files.
 *
 * The cut follows the boxes rather than the pills. The boxes are where the person was told to
 * put them, they are the same rectangles every time, and cutting on them means a face always
 * arrives with the same amount of surface round it, which is what the descriptor is measured
 * against.
 *
 * It reads the regions out of the original file rather than out of the copy the rest of this
 * file works on: that copy is decoded down to 1920 px for speed, and halving the resolution of
 * the reference throws away the imprint, which is the one thing a photograph of a pill has that
 * a measurement does not.
 *
 * @return how many files were written.
 */
private fun cut(source: File, labWidth: Int, pieces: List<Pair<Guide.Box, File>>): Int {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.absolutePath, bounds)
    if (bounds.outWidth <= 0 || labWidth <= 0) return 0

    // A region decoder reads the file as stored, so it is the one place left that has to know
    // the photograph is lying on its side. The boxes are in upright pixels; they are mapped back
    // into stored pixels to be read, and each piece is turned upright again before it is saved.
    val degrees = rotationOf(source)
    val (uprightWidth, uprightHeight) = Upright.sizeOf(bounds.outWidth, bounds.outHeight, degrees)
    val factor = uprightWidth / labWidth.toDouble()

    @Suppress("DEPRECATION")
    val decoder = BitmapRegionDecoder.newInstance(source.absolutePath, false) ?: return 0
    // Every region is decoded before anything is written: one of the files being written is the
    // file being read, and on the one-sided path it is the only one.
    val cuts = try {
        pieces.map { (box, _) ->
            val full = grown(box, factor, uprightWidth, uprightHeight)
            val stored = Upright.rawBox(full, bounds.outWidth, bounds.outHeight, degrees)
            decoder.decodeRegion(
                Rect(stored.left, stored.top, stored.right + 1, stored.bottom + 1),
                null,
            )
        }
    } finally {
        decoder.recycle()
    }

    var written = 0
    cuts.forEachIndexed { index, cut ->
        if (cut == null) return@forEachIndexed
        val upright = turn(cut, degrees)
        pieces[index].second.outputStream().use {
            upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
        }
        upright.recycle()
        written++
    }
    trace(
        "process: cut $written of ${pieces.size} at $degrees deg, " +
            "${pieces.first().second.length()} bytes",
    )
    return written
}

/**
 * One box in the full-size upright photograph, with a little of the surface round it.
 *
 * Inclusive at both ends, and inside the picture: a box at the edge of the frame is grown only
 * as far as there are pixels to grow into.
 */
private fun grown(box: Guide.Box, factor: Double, width: Int, height: Int): Guide.Box {
    val pad = box.width * factor * BOX_MARGIN
    val left = ((box.left * factor) - pad).toInt().coerceIn(0, width - 1)
    val top = ((box.top * factor) - pad).toInt().coerceIn(0, height - 1)
    val right = (((box.right + 1) * factor) + pad).toInt().coerceIn(left + 1, width) - 1
    val bottom = (((box.bottom + 1) * factor) + pad).toInt().coerceIn(top + 1, height) - 1
    return Guide.Box(left, top, right, bottom)
}
