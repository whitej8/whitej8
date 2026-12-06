package com.dosed.vision

import kotlin.math.hypot

/**
 * A coin in the frame, as a ruler.
 *
 * Harder than a card, and for one reason: **a coin is the same shape as a tablet.** A card is a
 * flat rectangle and nothing else in a reference photograph is, so finding it is a shape
 * question. A disc beside a disc is not, so this leans on the two things that do separate them.
 *
 * 1. **The person said a coin is there.** Which coin, too, so the diameter is known rather than
 *    guessed ([SizeReference]). Nothing here tries to tell a dime from a quarter: it cannot be
 *    done from a photograph with no scale in it, which is the whole problem being solved.
 * 2. **A coin is metal.** Struck nickel and cupronickel are grey: near zero in a and b, and
 *    middling in lightness. A white tablet is far lighter, a coloured one is far off the grey
 *    axis, and the two tests between them leave very little that is both.
 *
 * A cent is the exception, and it is why the colour test takes the choice as well as the size: a
 * penny is copper-plated zinc, so it sits well off the grey axis and warm, where the grey test
 * would never find it and a wider test would start finding brown tablets. The person said penny,
 * so a penny is what is looked for, and only then (user, 2026-12-05).
 *
 * Where it is not sure, it reports nothing, and the screen says the sizes were not checked. A
 * missed measurement costs a check; a wrong one passes a wrong pill (SPEC.md section 5).
 */
object CoinScale {

    /** A coin is round: its own rectangle is square. */
    const val MINIMUM_ROUNDNESS = 0.86

    /**
     * How much of its own rectangle a disc fills: π/4, which is 0.785.
     *
     * The band either side of it is for edge pixels and for a coin photographed slightly from
     * the side. The upper end matters most: it is what keeps a flat rectangle, which fills
     * essentially all of its own box, out of the running.
     */
    val DISC_FILL = 0.66..0.87

    /** How far off the grey axis a grey coin may be, in Lab a and b together. */
    const val MAXIMUM_CHROMA = 16.0

    /** How light a grey coin is. A white tablet sits above this, which is the point of it. */
    val METAL_LIGHTNESS = 35.0..80.0

    /**
     * A cent, which is the one coin with a colour.
     *
     * Copper is warm and middling dark: both a and b positive, chroma well clear of the grey the
     * other coins must sit in, and nowhere near as light as a white tablet. The floor on chroma
     * matters as much as the ceiling, because it is what stops this band from quietly re-admitting
     * every grey coin and every white pill to the penny's name.
     */
    val COPPER_CHROMA = 10.0..52.0
    val COPPER_LIGHTNESS = 22.0..70.0

    /**
     * A coin is far smaller than a card: a quarter next to a card is about a tenth of its area.
     * The floor is low enough for a dime at arm's length and high enough to skip the speckle.
     */
    const val MINIMUM_AREA_FRACTION = 0.004
    const val MAXIMUM_AREA_FRACTION = 0.30

    fun find(
        lab: LabImage,
        diameterMm: Double,
        copper: Boolean = false,
    ): CardScale.Scale? = coin(lab, copper)?.let { (_, box) ->
        CardScale.Scale(
            mmPerPixel = diameterMm / box.longSide,
            longSidePx = box.longSide.toInt(),
        )
    }

    fun findRegion(lab: LabImage, copper: Boolean = false): Segmenter.Region? =
        coin(lab, copper)?.first

    private fun coin(
        lab: LabImage,
        copper: Boolean,
    ): Pair<Segmenter.Region, OrientedBox.Box>? {
        val pixels = lab.pixels
        if (pixels.size <= 0) return null

        val backgroundColour = Segmenter.background(lab)
        val delta = Segmenter.foregroundDelta(lab, backgroundColour)
        val foreground = BooleanArray(pixels.size)
        for (index in 0 until pixels.size) {
            foreground[index] = lab.at(index).distanceTo(backgroundColour) >= delta
        }

        val minimum = (pixels.size * MINIMUM_AREA_FRACTION).toInt().coerceAtLeast(32)
        val maximum = (pixels.size * MAXIMUM_AREA_FRACTION).toInt()

        return Segmenter.components(foreground, pixels.width, pixels.height)
            .filter { it.area in minimum..maximum }
            .mapNotNull { region -> OrientedBox.of(region)?.let { region to it } }
            .filter { (region, box) ->
                looksLikeACoin(box) && looksLikeMetal(lab, region, copper)
            }
            // The largest, because a coin is bigger than the pills it is measuring: a dime is
            // 17.91 mm and the tablets beside it are a third of that.
            .maxByOrNull { (region, _) -> region.area }
    }

    internal fun looksLikeACoin(box: OrientedBox.Box): Boolean =
        box.aspect >= MINIMUM_ROUNDNESS && box.fill in DISC_FILL

    /**
     * The right metal, averaged over the whole face.
     *
     * Grey and not as light as a white tablet, or, for a cent, warm copper and darker still.
     */
    internal fun looksLikeMetal(
        lab: LabImage,
        region: Segmenter.Region,
        copper: Boolean = false,
    ): Boolean {
        if (region.area <= 0) return false
        var lightness = 0.0
        var a = 0.0
        var b = 0.0
        for (index in region.pixelIndices) {
            lightness += lab.l[index]
            a += lab.a[index]
            b += lab.b[index]
        }
        val count = region.area.toDouble()
        val meanA = a / count
        val meanB = b / count
        val chroma = hypot(meanA, meanB)
        val meanLightness = lightness / count

        if (!copper) {
            return chroma <= MAXIMUM_CHROMA && meanLightness in METAL_LIGHTNESS
        }
        // Warm as well as coloured: a red pill is off the grey axis too, but copper is red and
        // yellow together, which is the half of the plane a pill dye rarely sits in squarely.
        return meanA > 0.0 && meanB > 0.0 &&
            chroma in COPPER_CHROMA &&
            meanLightness in COPPER_LIGHTNESS
    }
}
