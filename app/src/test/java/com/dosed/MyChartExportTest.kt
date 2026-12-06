package com.dosed

import com.dosed.domain.ImportPlan
import com.dosed.domain.MedicationListSection
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The whole import chain over a real MyChart export, start to finish.
 *
 * Every other parser test is a hand-written block shaped like the real thing. This one is the
 * real thing: `app/src/test/resources/mychart-medications.txt` is an export of a live medication
 * list, six pages of it, with only the patient and the clinicians replaced. Ten prescriptions,
 * four of them expired, one with no directions at all, one taken in two different amounts at two
 * different times of day, and a refill line under every current one.
 *
 * It exists because the hand-written blocks all passed while the real file imported nothing at
 * all: a refill-by date of 1 December 2026 was being read as an expiry, so on 2 December every
 * current medicine in it was dropped as finished. A fixture that is a copy of the document is
 * the only kind that catches that.
 */
class MyChartExportTest {

    /** The day after the refill line in the fixture lapses, which is where this started. */
    private val today = LocalDate.of(2026, 12, 2)

    private val export: String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("mychart-medications.txt")) {
            "mychart-medications.txt is missing from the test resources"
        }.bufferedReader().use { it.readText() }

    private fun imported(): List<PrescriptionParser.ParsedMedicine> {
        val section = MedicationListSection.locate(export)
        assertTrue(
            "the medication list was not found in the export: $section",
            section is MedicationListSection.Outcome.Found,
        )
        return PrescriptionParser.parse(
            (section as MedicationListSection.Outcome.Found).text,
            today,
        ).medicines
    }

    /** What the import proposes, in the words it would be checked against the paper in. */
    private fun proposed(): List<String> =
        ImportPlan.from(imported()).map { planned ->
            val doses = if (planned.doses.isEmpty()) {
                "as needed"
            } else {
                planned.doses.joinToString(", ") { dose ->
                    "${dose.count} at %02d:%02d".format(dose.minuteOfDay / 60, dose.minuteOfDay % 60)
                }
            }
            "${planned.parsed.name} ${planned.parsed.strength}: $doses"
        }

    @Test
    fun `the export imports as six medicines, four of them daily`() {
        assertEquals(
            listOf(
                "folic acid 1 mg: 1 at 09:00",
                "lamoTRIgine 150 mg: 1 at 09:00, 2 at 21:00",
                "lamoTRIgine 100 mg: 1 at 09:00",
                "levETIRAcetam 1000 mg: 2 at 09:00, 2 at 21:00",
                "ondansetron 4 mg: as needed",
                "ergocalciferol 1.25 mg: as needed",
            ),
            proposed(),
        )
    }

    @Test
    fun `the four expired prescriptions are not in it at all`() {
        val names = imported().map { it.name.lowercase() }

        // Each of these states its own expiry in the file, years apart, and none of them is a
        // medicine any more. Left out entirely rather than imported switched off.
        listOf("lorazepam", "lidocaine", "famotidine", "levothyroxine").forEach { gone ->
            assertFalse("$gone was imported: $names", names.any { it.contains(gone) })
        }
    }

    @Test
    fun `a lapsed refill line does not end a single course`() {
        // "3 refills before December 1, 2026" under every current medicine, read on 2 December.
        // Nothing in the file states an expiry for any of them, so nothing has an end date and
        // nothing goes quiet.
        imported().forEach { medicine ->
            assertNull("${medicine.name} was given an end date", medicine.endsOn())
            assertFalse("${medicine.name} was treated as finished", medicine.looksFinished(today))
            // Nor does any of them state a course: these are taken until a prescriber says
            // otherwise, and a day supply is not a course (user, 2026-12-02).
            assertNull("${medicine.name} was given a course", medicine.courseDays)
        }
    }

    @Test
    fun `the refill date is still read, as the pharmacy detail it is`() {
        val folicAcid = imported().first { it.name == "folic acid" }

        assertEquals(3, folicAcid.refills)
        assertEquals(LocalDate.of(2026, 12, 1), folicAcid.refillsUntil)
    }

    @Test
    fun `the two lamotrigines stay apart`() {
        // Same name, different strengths, different schedules: 1 in the morning and 2 at
        // bedtime for the 150s, 1 a day for the 100s. Collapsing them by name would lose a
        // 300 mg dose.
        val both = imported().filter { it.name.equals("lamoTRIgine", ignoreCase = true) }

        assertEquals(listOf("150 mg", "100 mg"), both.map { it.strength })
        assertEquals(listOf(1, 2), both.first().splitCounts)
        assertNull(both.last().splitCounts)
    }

    @Test
    fun `nothing is invented for the one with no directions`() {
        // The export gives ergocalciferol a name, a strength and nothing else: no sig, no date.
        // A medicine with no stated frequency is as-needed, never a daily reminder at an hour
        // the app chose for it.
        val vitaminD = imported().first { it.name == "ergocalciferol" }

        assertTrue(vitaminD.asNeeded)
        assertNull(vitaminD.timesPerDay)
        assertTrue(vitaminD.suggestedTimes.isEmpty())
        assertEquals(PrescriptionParser.Confidence.LOW, vitaminD.confidence)
    }

    @Test
    fun `the as-needed one keeps its amount and stays off the schedule`() {
        val ondansetron = imported().first { it.name == "ondansetron" }

        // 2 tablets every 8 hours if needed: the amount matters for the check, the frequency
        // never becomes three reminders a day.
        assertEquals(2, ondansetron.countPerDose)
        assertTrue(ondansetron.asNeeded)
        assertTrue(ondansetron.suggestedTimes.isEmpty())
    }

    @Test
    fun `the dispensing detail below each medicine is read as its own`() {
        val levetiracetam = imported().first { it.name == "levETIRAcetam" }

        // A thousand milligrams, not one.
        assertEquals("1000 mg", levetiracetam.strength)
        assertEquals(LocalDate.of(2025, 12, 1), levetiracetam.prescribedOn)
        assertEquals(90, levetiracetam.daySupply)
        assertEquals(
            "Take 2 tablets (2,000 mg) by mouth twice daily.",
            levetiracetam.instructions,
        )
    }
}
