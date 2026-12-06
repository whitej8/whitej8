package com.dosed.vision

import kotlin.math.abs

/**
 * How many millimetres one pixel is, read off a bank card lying in the frame.
 *
 * **This is what makes size a thing the app can check at all.** Every other number in
 * [Descriptor] is a ratio, on purpose, so that it does not matter how far away the camera was.
 * The cost of that was stated in the descriptor's own documentation and turned out to be the
 * expensive one: two strengths of the same drug are often the same colour and the same shape and
 * differ only in diameter, so nothing in the pipeline could tell a 10 mg from a 20 mg. Taking the
 * wrong one of those is not a cosmetic failure (user, 2026-12-04).
 *
 * A card is the ruler because every card is the same card. ISO/IEC 7810 ID-1 is 85.60 mm by
 * 53.98 mm worldwide, so a credit, bank, loyalty or library card all measure the same, which is
 * not true of coins. At a hand's width of framing the card is about a thousand pixels long, so an
 * edge found two pixels out is a fifth of a percent of scale error: far finer than the difference
 * between two pill sizes.
 *
 * **It has to be lying flat. It does not have to be square to the frame.** Nobody lines a card up
 * with the edges of a photograph, and the first real frame this was tried on had the card at about
 * twenty degrees, where an axis-aligned bounding box is half as big again as the card and reports
 * the wrong ratio and half the fill. The shape is measured on the card's **own** rectangle now
 * ([OrientedBox]), at whatever angle it is lying.
 *
 * Flat is still required. A card tilted away from the camera is a trapezium whose long edge is
 * foreshortened by an unknown amount, and reading it as a rectangle would silently scale
 * everything wrongly. That is what the fill test catches: a trapezium does not fill its own
 * minimum rectangle. No scale is a check that says it could not measure, which is recoverable; a
 * wrong scale is a check that passes the wrong pill, which is not.
 */
object CardScale {

    /** ISO/IEC 7810 ID-1, the size of every bank card. */
    const val CARD_LONG_MM = 85.60
    const val CARD_SHORT_MM = 53.98

    /** Short over long, the shape the card has to be: about 0.63. */
    val CARD_ASPECT: Double = CARD_SHORT_MM / CARD_LONG_MM

    /**
     * How far from that shape a candidate may be.
     *
     * Wide enough to absorb edge pixels and a little rotation, narrow enough that a phone, a
     * notebook or a hand is not mistaken for a card.
     */
    const val ASPECT_TOLERANCE = 0.07

    /**
     * How much of its own minimum rectangle a card has to fill.
     *
     * A flat rectangle fills essentially all of it, whichever way round it is lying. This is the
     * test that rejects a card tilted away from the camera, along with every rounded or irregular
     * object: a disc fills only π/4 of its own rectangle.
     */
    const val MINIMUM_FILL = 0.86

    /** A card smaller than this is too far away to measure from; larger fills the frame. */
    const val MINIMUM_AREA_FRACTION = 0.05
    const val MAXIMUM_AREA_FRACTION = 0.80

    /**
     * @param mmPerPixel multiply a length in pixels by this to get millimetres
     * @param longSidePx the card's long edge as it was found, kept so a log can show the
     *   measurement this came from rather than only its conclusion
     */
    data class Scale(val mmPerPixel: Double, val longSidePx: Int)

    /** The card in this frame, or null if there is not one that can be measured. */
    private fun card(lab: LabImage): Pair<Segmenter.Region, OrientedBox.Box>? {
        val pixels = lab.pixels
        if (pixels.size <= 0) return null

        val backgroundColour = Segmenter.background(lab)
        val delta = Segmenter.foregroundDelta(lab, backgroundColour)
        val foreground = BooleanArray(pixels.size)
        for (index in 0 until pixels.size) {
            foreground[index] = lab.at(index).distanceTo(backgroundColour) >= delta
        }

        val minimum = (pixels.size * MINIMUM_AREA_FRACTION).toInt().coerceAtLeast(64)
        val maximum = (pixels.size * MAXIMUM_AREA_FRACTION).toInt()

        return Segmenter.components(foreground, pixels.width, pixels.height)
            .filter { it.area in minimum..maximum }
            .mapNotNull { region -> OrientedBox.of(region)?.let { region to it } }
            .filter { (_, box) -> looksLikeACard(box) }
            // The largest, because a card is the biggest flat rectangle anybody puts next to
            // their pills, and a smaller false match should not win over a real one.
            .maxByOrNull { (region, _) -> region.area }
    }

    /** The card as a region, for callers that want its outline rather than its scale. */
    fun findRegion(lab: LabImage): Segmenter.Region? = card(lab)?.first

    fun find(lab: LabImage): Scale? = card(lab)?.let { (_, box) ->
        Scale(
            mmPerPixel = CARD_LONG_MM / box.longSide,
            longSidePx = box.longSide.toInt(),
        )
    }

    internal fun looksLikeACard(region: Segmenter.Region): Boolean =
        OrientedBox.of(region)?.let(::looksLikeACard) ?: false

    internal fun looksLikeACard(box: OrientedBox.Box): Boolean =
        box.fill >= MINIMUM_FILL && abs(box.aspect - CARD_ASPECT) <= ASPECT_TOLERANCE
}
