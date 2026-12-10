package com.dosed.vision

import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * How far the phone is off flat, from the gravity sensor, and where to draw the bubble.
 *
 * **This measures the phone and not the medicines**, which is the whole reason it is advice and
 * not a gate. A level phone held over a tilted palm is the wrong photograph, confidently taken.
 * It is worth something only because the step before it asks for the pills on something flat: with
 * the pills horizontal and the phone horizontal, the camera is looking straight down at them, and
 * what is measured in the frame is the medicine rather than its foreshortening.
 *
 * What that is worth, measured on the user's own dose (2026-12-09): the pills in that photograph
 * were tilted 26 to 36 degrees, which shrinks a measurement by 11 to 19%. Two strengths of one
 * tablet differ by about 11%, so the error was larger than the thing being detected. At 10 degrees
 * it is 1.5%, and the question becomes answerable.
 *
 * The sensor reports the direction of the sky in the phone's own axes, so lying flat with the
 * screen up reads (0, 0, +9.81) and the rear camera points straight down.
 */
object Level {

    /** Inside this, the frame is square enough to measure from. 1.5% of size at the boundary. */
    const val LEVEL_ENOUGH_DEGREES = 10.0

    /** The tilt that puts the bubble against the rim. Past it the bubble simply stays there. */
    const val RIM_DEGREES = 20.0

    /**
     * @param degrees how far off flat, 0 lying face up, 90 stood on edge
     * @param x where the bubble sits, -1 at the left rim, +1 at the right
     * @param y the same down the screen, +1 at the bottom rim
     */
    data class Reading(val degrees: Double, val x: Double, val y: Double) {
        val level: Boolean get() = degrees <= LEVEL_ENOUGH_DEGREES
    }

    /**
     * @param x,y,z the gravity vector in the phone's axes, as the sensor gives it
     * @return null when the vector is too short to have a direction, as in free fall
     *
     * The bubble floats to the high side, the way the bubble in a spirit level does, so a bubble
     * sitting left means the left edge is raised. Nothing is being levelled against a surface
     * here, so the familiar behaviour is the one to copy.
     */
    fun read(x: Double, y: Double, z: Double, rim: Double = RIM_DEGREES): Reading? {
        val magnitude = sqrt(x * x + y * y + z * z)
        if (magnitude < 1e-3) return null
        val degrees = Math.toDegrees(acos((z / magnitude).coerceIn(-1.0, 1.0)))
        val sideways = hypot(x, y)
        // Dead flat: there is no direction to lean, so the bubble has nowhere to go.
        if (sideways < 1e-6) return Reading(degrees, 0.0, 0.0)
        val reach = min(1.0, degrees / rim)
        // The screen's y runs down and the phone's runs up, hence the sign.
        return Reading(degrees, x / sideways * reach, -y / sideways * reach)
    }
}
