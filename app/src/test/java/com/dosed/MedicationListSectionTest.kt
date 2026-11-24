package com.dosed

import com.dosed.domain.MedicationListSection
import com.dosed.domain.MedicationListSection.Outcome
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The medication list has to be found before anything is parsed, because everything else in a
 * clinical export also has drug names and units in it. SPEC.md section 7.
 */
class MedicationListSectionTest {

    private fun found(document: String): Outcome.Found =
        MedicationListSection.locate(document) as Outcome.Found

    @Test
    fun `takes the lines under a medications heading`() {
        val outcome = found(
            """
            MyChart Health Summary

            Current Medications
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals

            Allergies
            PENICILLIN 500 MG - rash
            """.trimIndent(),
        )

        assertTrue(outcome.text.contains("METFORMIN"))
        assertTrue(outcome.text.contains("Take 1 tablet"))
        assertEquals("Current Medications", outcome.headingLine)
    }

    @Test
    fun `stops at the next section, so an allergy is never a medicine`() {
        val outcome = found(
            """
            Medications:
            LISINOPRIL 10 MG TABS
            Take 1 tablet by mouth daily

            Allergies:
            PENICILLIN 500 MG - rash
            AMOXICILLIN 875 MG - hives
            """.trimIndent(),
        )

        assertTrue(outcome.text.contains("LISINOPRIL"))
        assertTrue("an allergy was inside the section", !outcome.text.contains("PENICILLIN"))
        assertTrue("an allergy was inside the section", !outcome.text.contains("AMOXICILLIN"))
    }

    @Test
    fun `an allergy with a strength does not import as a medicine`() {
        val document = """
            Allergies
            PENICILLIN 500 MG - rash
            Take 1 tablet by mouth daily was never prescribed

            Current Medications
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
        """.trimIndent()

        val section = found(document).text
        val medicines = PrescriptionParser.parse(section).medicines

        assertEquals(1, medicines.size)
        assertEquals("METFORMIN HCL ER", medicines.single().name)
    }

    @Test
    fun `lab results after the list are left out`() {
        val outcome = found(
            """
            Medication List
            ATORVASTATIN CALCIUM 20 MG TABS
            Take 2 tablets by mouth at bedtime

            Lab Results
            Sodium 140 mmol/L
            Vitamin D 25 ng/mL
            """.trimIndent(),
        )

        assertTrue(outcome.text.contains("ATORVASTATIN"))
        assertTrue("a lab panel was inside the section", !outcome.text.contains("Vitamin D"))
    }

    @Test
    fun `a second medications heading does not close the list`() {
        val outcome = found(
            """
            Current Medications
            METFORMIN HCL ER 500 MG TABS

            Discharge Medications
            LISINOPRIL 10 MG TABS

            Allergies
            PENICILLIN 500 MG - rash
            """.trimIndent(),
        )

        assertTrue(outcome.text.contains("METFORMIN"))
        assertTrue(outcome.text.contains("LISINOPRIL"))
        assertTrue(!outcome.text.contains("PENICILLIN"))
    }

    @Test
    fun `headings are tolerated in the shapes exports actually use`() {
        for (heading in listOf(
            "Medications",
            "MEDICATIONS:",
            "Current Medications",
            "Active Medications -",
            "# Medications",
            "- Medication List:",
            "1. Prescriptions",
            "Home Meds",
        )) {
            val outcome = MedicationListSection.locate("$heading\nMETFORMIN 500 MG TABS")
            assertTrue("did not open on '$heading'", outcome is Outcome.Found)
        }
    }

    @Test
    fun `a sentence that mentions medications is not a heading`() {
        val outcome = MedicationListSection.locate(
            """
            Medications were reviewed with the patient today.
            IBUPROFEN 400 MG was discussed and stopped.
            """.trimIndent(),
        )

        assertEquals(Outcome.NotFound, outcome)
    }

    @Test
    fun `no heading at all is reported rather than guessed at`() {
        val outcome = MedicationListSection.locate(
            """
            Visit Summary
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily
            """.trimIndent(),
        )

        assertEquals(Outcome.NotFound, outcome)
    }

    @Test
    fun `a heading with nothing under it is not a list`() {
        val outcome = MedicationListSection.locate(
            """
            Current Medications

            Allergies
            PENICILLIN 500 MG - rash
            """.trimIndent(),
        )

        assertEquals(Outcome.NotFound, outcome)
    }

    @Test
    fun `an empty document is not a list`() {
        assertEquals(Outcome.NotFound, MedicationListSection.locate(""))
    }
}
