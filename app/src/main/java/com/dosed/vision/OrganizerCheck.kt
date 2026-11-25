package com.dosed.vision

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reading a filled pill box.
 *
 * A second occasion to catch something being done wrong, at the point where pills leave the
 * bottle, which is where a mistake gets made once and then repeated for a week (SPEC.md
 * section 11).
 *
 * Find the box as the one large non-background region, take its corners as the extremes of x+y
 * and x-y, flatten it, cut it into the grid and check each compartment against its dose.
 *
 * **Nothing like this has ever run on a device.** The previous build's grid reader and warp were
 * tested as pure Kotlin and never saw a real box. This is written the same way, pure and
 * testable, and the whole feature stays unproven until a real box has been read correctly and a
 * wrong one caught.
 */
object OrganizerCheck {

    data class Corners(
        val topLeft: Pair<Int, Int>,
        val topRight: Pair<Int, Int>,
        val bottomRight: Pair<Int, Int>,
        val bottomLeft: Pair<Int, Int>,
    )

    data class Compartment(val row: Int, val column: Int, val pillCount: Int)

    sealed interface Result {
        data class Read(val compartments: List<Compartment>) : Result

        /** Too few compartments resolved: the answer is one photo per day, not a guess. */
        data class TooHard(val reason: String, val fix: String) : Result
    }

    /** The box: the largest region that is not the background. */
    fun findBox(lab: LabImage): Segmenter.Region? =
        Segmenter.regions(lab).maxByOrNull { it.area }

    /**
     * The four corners of a quadrilateral, taken as the extremes of x+y and x-y. Cheap, and
     * right for a rectangle photographed at an angle, which is what a pill box on a table is.
     */
    fun corners(region: Segmenter.Region, width: Int): Corners {
        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE
        var maxDiff = Int.MIN_VALUE
        var topLeft = 0 to 0
        var bottomRight = 0 to 0
        var topRight = 0 to 0
        var bottomLeft = 0 to 0

        for (index in region.pixelIndices) {
            val x = index % width
            val y = index / width
            val sum = x + y
            val diff = x - y
            if (sum < minSum) { minSum = sum; topLeft = x to y }
            if (sum > maxSum) { maxSum = sum; bottomRight = x to y }
            if (diff > maxDiff) { maxDiff = diff; topRight = x to y }
            if (diff < minDiff) { minDiff = diff; bottomLeft = x to y }
        }
        return Corners(topLeft, topRight, bottomRight, bottomLeft)
    }

    /**
     * Flatten the box to a rectangle and count what is in each compartment.
     *
     * The warp is a bilinear sample across the quadrilateral rather than a full projective
     * solve: a pill box photographed from above is close enough to a parallelogram that the
     * difference is smaller than the compartment walls.
     */
    fun read(
        pixels: Pixels,
        rows: Int,
        columns: Int,
    ): Result {
        if (rows <= 0 || columns <= 0) {
            return Result.TooHard("The box layout is not set.", "Set the rows and columns first.")
        }

        val lab = LabImage(pixels)
        val box = findBox(lab)
            ?: return Result.TooHard(
                "The box could not be made out.",
                "Photograph it against a surface that is not its colour.",
            )

        if (box.area < pixels.size * 0.08) {
            return Result.TooHard(
                "The box is too small in the frame.",
                "Fill the frame with it.",
            )
        }

        val corners = corners(box, pixels.width)
        val background = Segmenter.background(lab)
        val compartments = mutableListOf<Compartment>()

        for (row in 0 until rows) {
            for (column in 0 until columns) {
                // Sample the middle of the compartment, inside its walls.
                val u0 = (column + 0.2) / columns
                val u1 = (column + 0.8) / columns
                val v0 = (row + 0.2) / rows
                val v1 = (row + 0.8) / rows

                var different = 0
                var sampled = 0
                var u = u0
                while (u <= u1) {
                    var v = v0
                    while (v <= v1) {
                        val (x, y) = sample(corners, u, v)
                        if (x in 0 until pixels.width && y in 0 until pixels.height) {
                            val index = pixels.indexOf(x, y)
                            if (lab.at(index).distanceTo(background) >= Segmenter.BACKGROUND_DELTA_E) {
                                different++
                            }
                            sampled++
                        }
                        v += 0.02
                    }
                    u += 0.02
                }

                if (sampled == 0) {
                    return Result.TooHard(
                        "Not enough of the box could be resolved.",
                        "Photograph one day at a time instead.",
                    )
                }
                // How full a compartment is, as a rough count rather than a measurement: the
                // verdict is whether it matches its dose, not how many pixels are coloured.
                val fullness = different.toDouble() / sampled
                compartments += Compartment(row, column, (fullness * ESTIMATED_FULL).roundToInt())
            }
        }

        return Result.Read(compartments)
    }

    /** Bilinear position inside the quadrilateral, with (0,0) the top left corner. */
    private fun sample(corners: Corners, u: Double, v: Double): Pair<Int, Int> {
        fun lerp(a: Int, b: Int, t: Double) = a + ((b - a) * t)
        val topX = lerp(corners.topLeft.first, corners.topRight.first, u)
        val topY = lerp(corners.topLeft.second, corners.topRight.second, u)
        val bottomX = lerp(corners.bottomLeft.first, corners.bottomRight.first, u)
        val bottomY = lerp(corners.bottomLeft.second, corners.bottomRight.second, u)
        return (topX + (bottomX - topX) * v).toInt() to (topY + (bottomY - topY) * v).toInt()
    }

    /** What a compartment looks like when it holds roughly a full day's pills. */
    private const val ESTIMATED_FULL = 6

    /**
     * Whether a compartment matches the dose it is supposed to hold. Like a dose, a failure can
     * be overridden, and an overridden fill goes to the caregiver with the image.
     */
    fun matches(compartment: Compartment, expectedPills: Int, tolerance: Int = 1): Boolean =
        compartment.pillCount in
            max(0, expectedPills - tolerance)..(expectedPills + tolerance)

    fun problem(compartment: Compartment, dayName: String, expectedPills: Int): String = when {
        compartment.pillCount < expectedPills ->
            "$dayName looks short: ${compartment.pillCount} where ${expectedPills} should be."
        else ->
            "$dayName looks over: ${compartment.pillCount} where ${expectedPills} should be."
    }

    /** How many compartments a layout has, which is also how many days it covers. */
    fun compartmentCount(rows: Int, columns: Int): Int = max(0, rows) * max(0, min(columns, 24))
}
