package com.dosed.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The boxes drawn on the camera, and the millimetres they are worth.
 *
 * **This is the whole of the scale.** Every earlier build measured the reference out of the
 * photograph: find a disc, or find a rectangle, and work out millimetres per pixel from whatever
 * was found. On a wooden kitchen table that does not work, and it failed in the worst way
 * available, by finding something and measuring it as the coin (a 914 px "nickel" against a real
 * 470 px one, 2026-12-07). The person is holding the phone, so the person can put the card where
 * the app says: a box is drawn, the card is laid in it, and the scale is then known before a
 * single pixel is examined. Detection becomes verification, which is a far easier question.
 *
 * ISO/IEC 7810 ID-1 is 85.60 mm by 53.98 mm everywhere in the world, so any bank, loyalty, hotel
 * key or library card fills the same box. That is why the card is the only reference now: a coin
 * has no such guarantee, it has to be named by the person, and naming it wrong scales every pill
 * (user, 2026-12-08).
 *
 * Positions are fractions of the frame, so one layout serves the preview, the analysis frame and
 * the photograph alike, at any resolution, as long as all three share the 3:4 shape. The camera
 * holds its preview to that shape for exactly this reason.
 *
 * The two medication boxes sit above the card, side by side, straddling the middle of the frame:
 * the middle is where a phone's flash and its lens are both most even, and the corners are where
 * both are worst. The card takes the space below because reading a long straight edge survives
 * uneven light far better than finding the rim of a pale tablet does.
 */
object Guide {

    /**
     * How much of the frame's width the card's long edge covers.
     *
     * **This number is the working distance, and the working distance is set by the lens.** A
     * card filling this much of the frame means the frame is 85.60 / this millimetres across,
     * and the phone has to be held wherever that happens to be.
     *
     * Measured off the phone rather than guessed (moto G, 2026-12-09): main camera focal length
     * 4.266 mm, sensor 4.997 mm across, minimum focus distance 10 dioptres, which is 100 mm. A
     * frame of width W is seen at d = W x f / sensor, so the closest the lens can focus is a
     * frame 117 mm across. The previous 0.78 asked for a frame 110 mm across, which is a phone
     * held 94 mm away: inside the minimum focus distance, so the pills could never be properly
     * sharp, which is exactly the detail the imprint lives in.
     *
     * 0.70 is a frame 122 mm across, held 104 mm away, a few millimetres clear of the limit so a
     * hand that drifts closer still focuses. At that distance a 4096 px photograph is 33 pixels
     * per millimetre and a 10 mm tablet is 335 pixels across, which is plenty: sharp at 33 beats
     * soft at 37 every time.
     *
     * The medication boxes are defined against this, so they stay 42.8 mm whatever it is set to.
     * Only the distance changes.
     */
    const val CARD_WIDTH_FRACTION = 0.70

    /** ID-1: 53.98 mm across 85.60 mm. */
    const val CARD_SHAPE = 53.98 / 85.60

    /** Down the frame, as a fraction of its height. */
    const val CARD_CENTRE_Y = 0.70

    /**
     * How wide half the medication box is, as a fraction of the frame's width.
     *
     * 42.8 mm. Two 26 mm capsules lie in it with room to spare, and anything that cannot be dosed
     * out of a pill box, an inhaler or a bottle or a pen, overflows it and says so by overflowing.
     *
     * The two halves now share their border instead of standing apart with a gap: on screen they
     * are one box with a line down the middle, which reads as one place to put the pills rather
     * than two things to line up (user, 2026-12-09). Half the card's width, so the guide is a
     * column of two boxes the same width rather than a scatter.
     */
    const val MEDICATION_WIDTH_FRACTION = CARD_WIDTH_FRACTION / 2.0

    /** Down the frame, as a fraction of its height. */
    const val MEDICATION_CENTRE_Y = 0.30

    /** How much of the frame the card's long edge spans, in millimetres, start to finish. */
    val FRAME_WIDTH_MM: Double = SizeReference.CARD.millimetres / CARD_WIDTH_FRACTION

    /** A box on the frame, in that frame's own pixels, inclusive of its edges. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left + 1
        val height: Int get() = bottom - top + 1
        val centreX: Int get() = (left + right) / 2
        val centreY: Int get() = (top + bottom) / 2

        fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom

        /** The same box, grown or shrunk by a fraction of its own width. */
        fun inset(fraction: Double): Box {
            val by = (width * fraction).roundToInt()
            return Box(left + by, top + by, right - by, bottom - by)
        }
    }

    /** Where the three boxes fall on a frame of this size. */
    data class Layout(val card: Box, val faceUp: Box, val faceDown: Box) {
        val medications: List<Box> get() = listOf(faceUp, faceDown)

        /** The two halves as the one box they are drawn as, divider and all. */
        val medication: Box get() = Box(faceUp.left, faceUp.top, faceDown.right, faceDown.bottom)
    }

    fun layout(width: Int, height: Int): Layout {
        val cardWidth = width * CARD_WIDTH_FRACTION
        val cardHeight = cardWidth * CARD_SHAPE
        val cardCentreY = height * CARD_CENTRE_Y
        val card = Box(
            left = ((width - cardWidth) / 2.0).roundToInt(),
            top = (cardCentreY - cardHeight / 2.0).roundToInt(),
            right = ((width + cardWidth) / 2.0).roundToInt() - 1,
            bottom = (cardCentreY + cardHeight / 2.0).roundToInt() - 1,
        )

        val side = width * MEDICATION_WIDTH_FRACTION
        val medCentreY = height * MEDICATION_CENTRE_Y
        val top = (medCentreY - side / 2.0).roundToInt()
        val bottom = (medCentreY + side / 2.0).roundToInt() - 1
        val leftOfPair = (width - side * 2) / 2.0
        // Abutting, not overlapping: the divider belongs to the left half and the right half
        // starts after it, so no pixel is ever in both and a pill on the line goes to one side.
        val faceUp = Box(
            left = leftOfPair.roundToInt(),
            top = top,
            right = (leftOfPair + side).roundToInt() - 1,
            bottom = bottom,
        )
        val faceDown = Box(
            left = (leftOfPair + side).roundToInt(),
            top = top,
            right = (leftOfPair + side * 2).roundToInt() - 1,
            bottom = bottom,
        )
        return Layout(card = card, faceUp = faceUp, faceDown = faceDown)
    }

    /**
     * Millimetres per pixel, from the width of the frame alone.
     *
     * No photograph is consulted. This is true of any frame the guide was obeyed in, which is
     * what the capture gate is for.
     */
    fun mmPerPixel(frameWidth: Int): Double = FRAME_WIDTH_MM / frameWidth

    /**
     * Where the card's edges actually are, against where the box says they should be.
     *
     * Each edge is found by walking a line across the box's border and keeping the strongest
     * step in brightness along it. A card laid on a plainer-than-it is surface gives four strong
     * steps; a frame with no card in it gives none worth the name. Several lines per edge, and
     * the median of them, so a pill sitting against the border cannot move the answer.
     *
     * **A step is not enough on its own, which is what the first build of this got wrong.** It
     * took the biggest brightness jump within reach of each border, and on an empty frame with
     * any texture at all there is always one. The offsets it found were then noise spread evenly
     * either side of the border, and the median of noise sits at zero, which is exactly what a
     * perfectly filled box looks like. The shutter fired on an empty table (user, 2026-12-09).
     * So an edge now has to be an edge: a big enough step, the same way round along its whole
     * length, landing in the same place on line after line, on all four sides, all four crossing
     * the same way. Noise satisfies none of those and a card satisfies all five.
     */
    object Fit {

        /** How far either side of the border to look, as a fraction of the box's width. */
        const val SEARCH = 0.10

        /** How close to the border an edge has to land to count as filling it. */
        const val TOLERANCE = 0.035

        /**
         * How big a brightness step counts as an edge, out of 255.
         *
         * 9 was noise. A card on a surface it can be told apart from clears 20 easily; one that
         * cannot is the case this gate is supposed to refuse, and it says "Finding card" instead
         * of guessing.
         */
        const val STEP = 20.0

        /** Lines walked per edge. Odd, so the median is one of them. */
        const val LINES = 7

        /** How many of those lines have to agree before the edge is believed. */
        const val AGREEING = LINES / 2 + 1

        enum class Verdict {
            /** No card edge worth the name. The box is empty, or the surface and card match. */
            NOT_FOUND,

            /** The card is inside the box: the phone is too far away. */
            TOO_SMALL,

            /** The card is over the box: the phone is too close. */
            TOO_BIG,

            /** Edges found, but not square to the lens. */
            CROOKED,

            /** All four edges on the box. The frame is worth photographing. */
            FILLED,
        }

        /**
         * @param luma brightness at a point of the frame, 0 to 255, in the frame's own
         *   coordinates. Out of bounds must return a negative number.
         */
        fun check(box: Box, frameWidth: Int, frameHeight: Int, luma: (Int, Int) -> Double): Verdict {
            val reach = max(2, (box.width * SEARCH).roundToInt())
            val tolerance = max(1, (box.width * TOLERANCE).roundToInt())

            val edges = Side.entries.map { edge(box, reach, tolerance, it, frameWidth, frameHeight, luma) }

            // All four, not three. A card has four edges, and allowing one to be missing was
            // allowing a quarter of the evidence to be absent.
            if (edges.any { it == null }) return Verdict.NOT_FOUND
            val sides = edges.filterNotNull()

            // Every side has to cross the same way. Walking outward from the middle of the box
            // crosses card to surface on all four sides, so a real card darkens on all four or
            // brightens on all four. Noise does not agree with itself about this.
            if (sides.map { it.rising }.distinct().size > 1) return Verdict.NOT_FOUND

            // Positive is outside the box, negative is inside it.
            val offsets = sides.map { it.offset }
            if (offsets.all { abs(it) <= tolerance }) return Verdict.FILLED

            val outside = offsets.count { it > tolerance }
            val inside = offsets.count { it < -tolerance }
            return when {
                inside > 0 && outside > 0 -> Verdict.CROOKED
                inside > 0 -> Verdict.TOO_SMALL
                outside > 0 -> Verdict.TOO_BIG
                else -> Verdict.CROOKED
            }
        }

        private enum class Side { LEFT, RIGHT, TOP, BOTTOM }

        /** One side of the card: where it fell, and which way the brightness went crossing it. */
        private data class Edge(val offset: Int, val rising: Boolean)

        /**
         * How far this edge of the card sits from this side of the box, in pixels, positive
         * outwards. Null when nothing along the side looks like an edge.
         */
        private fun edge(
            box: Box,
            reach: Int,
            tolerance: Int,
            side: Side,
            frameWidth: Int,
            frameHeight: Int,
            luma: (Int, Int) -> Double,
        ): Edge? {
            val vertical = side == Side.LEFT || side == Side.RIGHT
            val along = if (vertical) box.height else box.width
            val found = mutableListOf<Edge>()

            for (line in 1..LINES) {
                val at = along * line / (LINES + 1)
                var best = 0.0
                var bestOffset: Int? = null
                var bestRising = false
                var previous = -1.0
                for (outward in -reach..reach) {
                    // `outward` is distance from the border, away from the middle of the box,
                    // whichever side this is. Positive is outside the box, negative inside, and
                    // that sign is what the verdict above reads.
                    val x: Int
                    val y: Int
                    when (side) {
                        Side.LEFT -> { x = box.left - outward; y = box.top + at }
                        Side.RIGHT -> { x = box.right + outward; y = box.top + at }
                        Side.TOP -> { x = box.left + at; y = box.top - outward }
                        Side.BOTTOM -> { x = box.left + at; y = box.bottom + outward }
                    }
                    if (x < 0 || y < 0 || x >= frameWidth || y >= frameHeight) {
                        previous = -1.0
                        continue
                    }
                    val value = luma(x, y)
                    if (value < 0) {
                        previous = -1.0
                        continue
                    }
                    if (previous >= 0) {
                        val jump = abs(value - previous)
                        if (jump > best) {
                            best = jump
                            bestOffset = outward
                            // Going outward: brighter means the surface outruns the card.
                            bestRising = value > previous
                        }
                    }
                    previous = value
                }
                if (best >= STEP && bestOffset != null) found += Edge(bestOffset, bestRising)
            }

            if (found.size < AGREEING) return null

            // The lines have to agree which way the step goes, and then where it is. A straight
            // edge gives the same answer seven times; a run of texture gives seven answers.
            val rising = found.count { it.rising } >= found.count { !it.rising }
            val agreeing = found.filter { it.rising == rising }
            if (agreeing.size < AGREEING) return null

            val offsets = agreeing.map { it.offset }.sorted()
            val median = offsets[offsets.size / 2]
            if (offsets.count { abs(it - median) <= tolerance } < AGREEING) return null
            return Edge(median, rising)
        }
    }

    /**
     * The surface the medicines are lying on, taken from the ring around the card's box.
     *
     * The band just outside the card is surface by construction: the card fills the box, so what
     * is beyond it is table and nothing else. Every earlier build inferred this colour from the
     * picture with Otsu's method, which assumes two groups of pixels. A faux-leather checkbook
     * has two and lands correctly; a wooden table has three, dark grain, light wood and the
     * objects, and Otsu splits the wood, returning a fifth of the frame as foreground when the
     * objects are a twelfth of it. Nothing is inferred here. It is sampled from a place the
     * person was asked to leave empty.
     */
    fun surfaceOf(lab: LabImage, layout: Layout): Lab {
        val pixels = lab.pixels
        val outer = layout.card.inset(-SURFACE_BAND)
        var l = 0.0
        var a = 0.0
        var b = 0.0
        var count = 0
        for (y in max(0, outer.top)..min(pixels.height - 1, outer.bottom)) {
            for (x in max(0, outer.left)..min(pixels.width - 1, outer.right)) {
                if (layout.card.contains(x, y)) continue
                val index = pixels.indexOf(x, y)
                l += lab.l[index]
                a += lab.a[index]
                b += lab.b[index]
                count++
            }
        }
        if (count == 0) return Segmenter.background(lab)
        return Lab(l / count, a / count, b / count)
    }

    /** How wide the surface band round the card is, as a fraction of the card box's width. */
    const val SURFACE_BAND = 0.06

    /**
     * How far from the surface colour a pixel has to be to be part of a medicine.
     *
     * [Segmenter.BACKGROUND_DELTA_E] is the same idea with the threshold found per frame. Here
     * the surface is known, so the threshold is a fixed distance in Lab and the frame cannot
     * argue with it. A pill that is within this of the surface it is on is a pill the person has
     * to move, and the screen says so.
     */
    const val MEDICINE_DELTA_E = 14.0

    /**
     * The medicines, found only where the person was asked to put them.
     *
     * Two boxes, searched one at a time, so a region can never span both and two pills can never
     * be read as one. Everything outside the boxes is ignored: it may be the card, a sleeve, the
     * edge of the table or the rest of the kitchen, and none of it is a medicine.
     */
    fun medicinesIn(lab: LabImage, box: Box, surface: Lab): List<Segmenter.Region> {
        val pixels = lab.pixels
        val mask = BooleanArray(pixels.size)
        val left = max(0, box.left)
        val right = min(pixels.width - 1, box.right)
        val top = max(0, box.top)
        val bottom = min(pixels.height - 1, box.bottom)
        if (right <= left || bottom <= top) return emptyList()

        var inside = 0
        for (y in top..bottom) {
            for (x in left..right) {
                val index = pixels.indexOf(x, y)
                if (lab.at(index).distanceTo(surface) >= MEDICINE_DELTA_E) {
                    mask[index] = true
                    inside++
                }
            }
        }

        val area = (right - left + 1) * (bottom - top + 1)
        // A pill is a real share of its own box, which is what makes this cheap to filter: the
        // box is 42 mm and the smallest thing worth dosing is a few millimetres across.
        val minimum = max(12, (area * MINIMUM_OF_BOX).toInt())
        val maximum = (area * MAXIMUM_OF_BOX).toInt()
        if (inside > area * CROWDED) return emptyList()

        return Segmenter.components(mask, pixels.width, pixels.height)
            .filter { it.area in minimum..maximum }
            .sortedByDescending { it.area }
    }

    /** The smallest share of its box a medicine may be. 4 mm across a 42 mm box. */
    const val MINIMUM_OF_BOX = 0.006

    /** The largest. A 42 mm box holds a 30 mm tablet and nothing bigger is dosed this way. */
    const val MAXIMUM_OF_BOX = 0.45

    /**
     * More of the box than this being unlike the surface means the surface is not plain, so
     * nothing in the box can be trusted to be a medicine. This is the patterned-counter case,
     * and it ends in a sentence asking for a different surface rather than in a measurement.
     */
    const val CROWDED = 0.55
}
