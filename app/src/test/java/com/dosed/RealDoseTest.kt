package com.dosed

import com.dosed.vision.CaptureGate
import com.dosed.vision.CoinScale
import com.dosed.vision.Descriptor
import com.dosed.vision.LabImage
import com.dosed.vision.Match
import com.dosed.vision.OrientedBox
import com.dosed.vision.Pixels
import com.dosed.vision.Segmenter
import com.dosed.vision.SizeCheck
import com.dosed.vision.SizeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.DataInputStream

/**
 * The whole pipeline, on photographs off the phone, with nothing hand-fed to it.
 *
 * [MatchTest] checks the ordering against measurements typed in by hand, which proves the logic
 * and nothing about the images. This one starts from five real frames and runs what the app
 * runs: segment, find the nickel, measure, describe, match. Every number comes out of the code
 * under test.
 *
 * The photographs, taken on a wooden kitchen table on 2026-12-07: three medicines photographed
 * one at a time beside a nickel, then all three together with no coin in the frame. A big white
 * oval, a white caplet, and a small yellow round tablet. The two white ones photograph as the
 * same colour, which is the case the shape-size-colour order exists for.
 *
 * The frames are 480 px wide because that is what `scaledToCheckSize` hands the check on the
 * phone. They are raw ARGB for the reason given in [RealFrameTest]: these tests compile against
 * `android.jar`, which has no `ImageIO`.
 *
 * **It does not pass, and what stops it is upstream of everything it was written to test.**
 * `Segmenter.background` takes one colour for the table and `foregroundDelta` takes everything
 * far enough from it, and on this wood that is 19% to 25% of the frame when the objects on it
 * are about 8%. The grain and the shadows come back as foreground too, which glues the coin and
 * the tablets into one blob: in `ref-white-oval` the largest component is 258 x 208 px with the
 * nickel inside it. `CoinScale` then finds no disc, so no reference gets a size, so there is
 * nothing for the size stage to work with. It is not a resolution problem; it was tried at 320,
 * 480, 640, 960, 1280 and 1920, and the foreground fraction barely moves. Where a nickel is
 * reported at all it is the blob being measured: 914 px across at 1920, against a real coin of
 * about 470.
 *
 * This is the same failure as the reference photographs on the phone that stored no size at all,
 * and the same as the walkthrough that "found the nickel but not the meds" (user, 2026-12-07).
 * The fixtures stay because they are the start of the corpus every threshold in this package is
 * waiting on, and this test is what passes when the segmenter can tell wood from a tablet.
 */
@Ignore("Segmenter cannot separate objects from a wooden table: see the class comment.")
class RealDoseTest {

    private val nickel = SizeReference.NICKEL

    private fun frame(name: String): Pixels {
        val stream = requireNotNull(
            javaClass.getResourceAsStream("/frames/$name.argb"),
        ) { "$name is missing from test resources" }
        DataInputStream(stream.buffered()).use { data ->
            val width = data.readInt()
            val height = data.readInt()
            val argb = IntArray(width * height) { data.readInt() }
            return Pixels(width, height, argb)
        }
    }

    /** What enrolment does: find the coin, find the pill, record its size and its descriptor. */
    private fun enrol(id: Long, name: String, fixture: String): Match.Candidate {
        val lab = LabImage(frame(fixture))
        val scale = CoinScale.find(lab, nickel.millimetres)
        assertNotNull("no nickel found in $fixture", scale)

        val regions = CaptureGate.pillRegions(lab, nickel)
        assertTrue("no pill found in $fixture", regions.isNotEmpty())
        val region = regions.maxByOrNull { it.area }!!
        val box = requireNotNull(OrientedBox.of(region)) { "no outline for the pill in $fixture" }
        val mm = scale!!.mmPerPixel

        println(
            "%-18s nickel %5.1f px -> %.4f mm/px   pill %5.1f x %5.1f px = %4.1f x %4.1f mm"
                .format(
                    fixture, scale.longSidePx.toDouble(), mm,
                    box.longSide, box.shortSide, box.longSide * mm, box.shortSide * mm,
                ),
        )

        return Match.Candidate(
            medicineId = id,
            name = name,
            faces = listOf(Descriptor.of(lab, region, region.longSide)),
            size = SizeCheck.Known(
                lengthMm = box.longSide * mm,
                widthMm = box.shortSide * mm,
            ),
        )
    }

    private fun enrolled() = listOf(
        enrol(1, "big white oval", "ref-white-oval"),
        enrol(2, "white caplet", "ref-white-caplet"),
        enrol(3, "small yellow round", "ref-yellow-round"),
    )

    /** What the dose check does with the photograph: segment it, drop the ruler, describe it. */
    private fun doseSeen(fixture: String): List<Match.Seen> {
        val lab = LabImage(frame(fixture))
        val regions = CaptureGate.pills(lab, Segmenter.regions(lab, 3), nickel)
        val largest = regions.maxOfOrNull { it.longSide } ?: 0
        return regions.map { region ->
            val box = OrientedBox.of(region)
            println(
                "   region %4d x %4d px  oriented %5.1f x %5.1f  area %6d  split %s".format(
                    region.longSide, region.shortSide,
                    box?.longSide ?: -1.0, box?.shortSide ?: -1.0, region.area, region.split,
                ),
            )
            Match.Seen(
                longSidePx = box?.longSide ?: region.longSide.toDouble(),
                shortSidePx = box?.shortSide ?: region.shortSide.toDouble(),
                descriptor = Descriptor.of(lab, region, largest),
                measurable = !region.split,
            )
        }
    }

    @Test
    fun `the nickel is found in all three reference photographs`() {
        for (fixture in listOf("ref-white-oval", "ref-white-caplet", "ref-yellow-round")) {
            val scale = CoinScale.find(LabImage(frame(fixture)), nickel.millimetres)
            assertNotNull("no nickel in $fixture", scale)
        }
    }

    @Test
    fun `the three tablets are found and named, with no coin in the dose photograph`() {
        val candidates = enrolled()

        for (fixture in listOf("dose-three-tablets", "dose-three-tablets-2")) {
            println("--- $fixture")
            val seen = doseSeen(fixture)
            assertEquals("$fixture: wrong number of pills found", 3, seen.size)

            val results = Match.run(seen, candidates)
            for ((i, result) in results.withIndex()) {
                println(
                    "   pill %d -> %-20s by %-7s size error %s".format(
                        i, result.candidate?.name ?: "nothing", result.decidedBy,
                        result.sizeError?.let { "%.3f".format(it) } ?: "none",
                    ),
                )
            }

            assertEquals(
                "$fixture: every medicine should be named exactly once",
                setOf("big white oval", "white caplet", "small yellow round"),
                results.mapNotNull { it.candidate?.name }.toSet(),
            )
            assertEquals(
                "$fixture: three pills, three names",
                3,
                results.mapNotNull { it.candidate?.name }.size,
            )
        }
    }

    @Test
    fun `the sizes the pile implies agree with each other`() {
        val candidates = enrolled()
        val seen = doseSeen("dose-three-tablets-2")
        val results = Match.run(seen, candidates)

        val verdict = SizeCheck.check(
            results.mapIndexedNotNull { i, result ->
                result.candidate?.let {
                    SizeCheck.Candidate(
                        name = it.name,
                        seen = SizeCheck.Measured(
                            longSidePx = seen[i].longSidePx.toInt(),
                            shortSidePx = seen[i].shortSidePx.toInt(),
                        ),
                        known = it.size,
                    )
                }
            },
        )

        assertEquals(verdict.toString(), SizeCheck.Verdict.Agrees, verdict)
    }
}
