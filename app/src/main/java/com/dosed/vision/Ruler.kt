package com.dosed.vision

/**
 * What the pills are measured against.
 *
 * A photograph has no scale in it. Two tablets of the same medicine at different strengths can
 * differ by two millimetres and nothing else, so size is the only thing that separates them, and
 * size needs something of known size in the frame beside them (SPEC.md section 5).
 *
 * A card was the only answer for a while, because **ISO/IEC 7810 ID-1 is 85.60 mm by 53.98 mm
 * everywhere in the world**: a bank, loyalty, hotel-key or library card all measure the same, so
 * "a magnetic stripe card or similar" names the shape rather than the account. A coin does not
 * have that property, which is why coins were ruled out. They are back because not everybody has
 * a card to hand at the kitchen table and a coin is in every pocket (user, 2026-12-04), and the
 * property they lack is supplied by the person instead: **they say what they are about to use,
 * on the screen that sends them to the camera.** US coins only, for now.
 *
 * A guessed coin would be the worst outcome this app has: a quarter read as a nickel scales every
 * pill by 1.14, and a wrong scale passes a wrong pill silently. So nothing guesses. The answer
 * says what is going in the frame, and the camera either finds a disc of the right shape and the
 * right metal or reports no measurement at all.
 *
 * @param label how it reads inside a sentence: "Put 2 pills down with your quarter".
 * @param choice how it reads on the chip that is tapped to choose it.
 * @param millimetres the long edge of a card, or the diameter of a coin.
 * @param copper true for the one coin that is not grey. A cent is copper-plated zinc and sits
 *   well off the grey axis, so the colour test that finds every other coin would never find it.
 */
enum class SizeReference(
    val label: String,
    val choice: String,
    val millimetres: Double,
    val copper: Boolean = false,
) {
    /**
     * The long edge of any card of the usual shape.
     *
     * The choice reads "Card" and not "Magnetic Stripe Card (or similar)": that was too long for
     * the button it sits in (user, 2026-12-07), and what counts as a card is said under the
     * buttons where there is room for it.
     */
    CARD("card", "Card", 85.60),

    /** US 25c, 24.26 mm. */
    QUARTER("quarter", "Quarter", 24.26),

    /** US 10c, 17.91 mm, the smallest US coin in circulation. */
    DIME("dime", "Dime", 17.91),

    /** US 5c, 21.21 mm. The odd one: a nickel is wider than a dime and thicker than both. */
    NICKEL("nickel", "Nickel", 21.21),

    /** US 1c, 19.05 mm, and the only copper one. */
    PENNY("penny", "Penny", 19.05, copper = true),
    ;

    val isCard: Boolean get() = this == CARD

    companion object {
        /** Back from the stored name, falling back to the card rather than to nothing. */
        fun named(name: String?): SizeReference =
            entries.firstOrNull { it.name == name } ?: CARD
    }
}

/** The chosen reference, found in a frame: the card's rectangle or the coin's disc. */
object Ruler {

    fun find(lab: LabImage, reference: SizeReference): CardScale.Scale? =
        if (reference.isCard) {
            CardScale.find(lab)
        } else {
            CoinScale.find(lab, reference.millimetres, reference.copper)
        }

    /**
     * The reference as a region, so everything lying on it can be told from everything beside it.
     *
     * A card carries printing, a chip and a shine, each about the size of a tablet; a coin carries
     * a face and a date. None of them is a pill.
     */
    fun region(lab: LabImage, reference: SizeReference): Segmenter.Region? =
        if (reference.isCard) {
            CardScale.findRegion(lab)
        } else {
            CoinScale.findRegion(lab, reference.copper)
        }
}
