package com.dosed

import com.dosed.domain.ExpectedLine
import com.dosed.vision.Descriptor
import com.dosed.vision.DoseCheck
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.QualityGate
import com.dosed.vision.Segmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * The check, against pictures built in the test rather than taken on a phone.
 *
 * These are synthetic: discs of known colour on a known background. They pin the rules, which is
 * what they can do. **They do not say the thresholds are right**: that needs the photo corpus,
 * and until there is one every number in `Distance` is a starting point (SPEC.md section 5).
 */
class DoseCheckTest {

    private val width = 240
    private val height = 240

    private fun scene(vararg pills: Pill): Pixels {
        val argb = IntArray(width * height) { COUNTER }
        for (pill in pills) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val dx = (x - pill.x).toDouble() / pill.radiusX
                    val dy = (y - pill.y).toDouble() / pill.radiusY
                    if (hypot(dx, dy) <= 1.0) argb[y * width + x] = pill.colour
                }
            }
        }
        return Pixels(width, height, argb)
    }

    private data class Pill(
        val x: Int,
        val y: Int,
        val colour: Int,
        val radiusX: Int = 22,
        val radiusY: Int = 22,
    )

    private fun enrolledFrom(name: String, id: Long, pill: Pill): DoseCheck.Enrolled {
        val reference = scene(pill.copy(x = width / 2, y = height / 2))
        val lab = LabImage(reference)
        val region = Segmenter.regions(lab).single()
        return DoseCheck.Enrolled(
            medicineId = id,
            name = name,
            faces = listOf(Descriptor.of(lab, region, region.longSide)),
        )
    }

    private fun line(id: Long, name: String, count: Int) =
        ExpectedLine(id, name, "10 mg", count, requiresImage = true)

    private val white = 0xFFF2F0EA.toInt()
    private val pink = 0xFFE59AA8.toInt()
    private val yellow = 0xFFEFCF77.toInt()
    private val blue = 0xFF3F6FB4.toInt()

    private val metformin = enrolledFrom("Metformin", 1, Pill(0, 0, white))
    private val lisinopril = enrolledFrom("Lisinopril", 2, Pill(0, 0, pink))
    private val atorvastatin = enrolledFrom("Atorvastatin", 3, Pill(0, 0, yellow))
    private val enrolled = listOf(metformin, lisinopril, atorvastatin)

    private fun check(pixels: Pixels, expected: List<ExpectedLine>) =
        DoseCheck.run(pixels, expected, enrolled, doseName = "9:00 PM")

    @Test
    fun `the right handful is done`() {
        val photo = scene(
            Pill(60, 70, white),
            Pill(150, 70, pink),
            Pill(60, 170, yellow),
            Pill(150, 170, yellow),
        )

        val outcome = check(
            photo,
            listOf(line(1, "Metformin", 1), line(2, "Lisinopril", 1), line(3, "Atorvastatin", 2)),
        )

        assertEquals(DoseCheck.Verdict.YouDosed, outcome.verdict)
    }

    @Test
    fun `an overcount is named outright, as a dosage error`() {
        val photo = scene(
            Pill(60, 70, white),
            Pill(150, 70, white),
            Pill(60, 170, pink),
        )

        val outcome = check(photo, listOf(line(1, "Metformin", 1), line(2, "Lisinopril", 1)))
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertTrue(verdict.problem, verdict.problem.contains("Metformin dosage exceeded"))
        assertEquals("Please check your dosage and try again.", verdict.fix)
        assertEquals(DoseCheck.DOSAGE_ERROR, verdict.headline)
    }

    @Test
    fun `a missing medicine is named, never "a pill is missing"`() {
        val photo = scene(Pill(60, 70, white), Pill(150, 70, pink))

        val outcome = check(
            photo,
            listOf(line(1, "Metformin", 1), line(2, "Lisinopril", 1), line(3, "Atorvastatin", 2)),
        )
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertTrue(verdict.problem, verdict.problem.contains("Atorvastatin"))
        assertTrue(verdict.problem, !verdict.problem.contains("a pill is missing"))
    }

    @Test
    fun `a medicine from another dose is named, and where it belongs`() {
        val photo = scene(Pill(60, 70, white), Pill(150, 70, yellow))

        val outcome = check(photo, listOf(line(1, "Metformin", 1)))
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertTrue(verdict.problem, verdict.problem.contains("Atorvastatin is not in the 9:00 PM dose"))
    }

    @Test
    fun `something enrolled nowhere reads as an unidentified item`() {
        val photo = scene(Pill(60, 70, white), Pill(150, 70, blue))

        val outcome = check(photo, listOf(line(1, "Metformin", 1)))
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertTrue(verdict.problem, verdict.problem.contains("Unidentified item"))
        assertEquals("Please remove it and try again.", verdict.fix)
    }

    @Test
    fun `too dark is reported as too dark, before anything looks for pills`() {
        val dark = Pixels(width, height, IntArray(width * height) { 0xFF0A0A0A.toInt() })

        val outcome = check(dark, listOf(line(1, "Metformin", 1)))
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertEquals("Too dark to see the pills.", verdict.problem)
        assertEquals("Turn a light on and try again.", verdict.fix)
        // A dark room is not a dosing mistake, and the headline does not accuse anybody of one.
        assertEquals(DoseCheck.PHOTO_ERROR, verdict.headline)
        assertEquals(0, outcome.regionsFound)
    }

    @Test
    fun `nothing enrolled is said plainly rather than failed`() {
        val photo = scene(Pill(60, 70, white))

        val outcome = DoseCheck.run(photo, listOf(line(1, "Metformin", 1)), emptyList(), "9:00 PM")
        val verdict = outcome.verdict as DoseCheck.Verdict.NotRight

        assertTrue(verdict.fix, verdict.fix.contains("reference photos"))
    }

    @Test
    fun `the check says which path answered`() {
        val photo = scene(Pill(60, 70, white))

        // No embedder on this phone, so the coarse fallback ran and the screen can say so.
        assertEquals(false, check(photo, listOf(line(1, "Metformin", 1))).usedEmbedder)
    }

    @Test
    fun `the quality gate measures what it says it measures`() {
        val flat = Pixels(width, height, IntArray(width * height) { COUNTER })
        val detailed = scene(Pill(60, 70, white), Pill(150, 170, pink))

        assertTrue(QualityGate.sharpness(flat) < QualityGate.sharpness(detailed))
    }

    private companion object {
        /** A mid grey counter, light enough to pass the exposure gate. */
        const val COUNTER = 0xFF6E6A62.toInt()
    }
}
