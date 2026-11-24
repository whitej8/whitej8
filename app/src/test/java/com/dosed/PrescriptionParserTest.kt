package com.dosed

import com.dosed.domain.MedicationForm
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/**
 * A misread dose is a dosing error, so the parser's rules are pinned down here rather than
 * trusted. Nothing it produces is ever applied without review, but it should still be right.
 */
class PrescriptionParserTest {

    private fun parseOne(text: String): PrescriptionParser.ParsedMedicine =
        PrescriptionParser.parse(text).medicines.single()

    @Test
    fun `reads name, strength, dose and frequency from a plain label`() {
        val medicine = parseOne("Metformin 500 mg\nTake 2 tablets twice daily")
        assertEquals("Metformin", medicine.name)
        assertEquals("500 mg", medicine.strength)
        assertEquals(2, medicine.countPerDose)
        assertEquals(2, medicine.timesPerDay)
        assertEquals(MedicationForm.TABLET, medicine.form)
        assertEquals(PrescriptionParser.Confidence.HIGH, medicine.confidence)
    }

    @Test
    fun `twice daily proposes morning and evening`() {
        val medicine = parseOne("Metformin 500 mg\nTake 1 tablet twice daily")
        assertEquals(listOf(LocalTime.of(9, 0), LocalTime.of(21, 0)), medicine.suggestedTimes)
    }

    @Test
    fun `three and four times a day spread through the waking hours`() {
        assertEquals(3, PrescriptionParser.defaultTimes(3).size)
        assertEquals(
            listOf(
                LocalTime.of(8, 0),
                LocalTime.of(12, 0),
                LocalTime.of(16, 0),
                LocalTime.of(20, 0),
            ),
            PrescriptionParser.defaultTimes(4),
        )
    }

    @Test
    fun `sig shorthand is understood`() {
        assertEquals(2, parseOne("Amlodipine 5 mg\nTake 1 tablet BD").timesPerDay)
        assertEquals(3, parseOne("Amoxicillin 250 mg\nTake 1 capsule TDS").timesPerDay)
        assertEquals(4, parseOne("Ibuprofen 400 mg\nTake 1 tablet QDS").timesPerDay)
        assertEquals(1, parseOne("Ramipril 2.5 mg\nTake 1 tablet OD").timesPerDay)
    }

    @Test
    fun `every N hours is converted to doses per day`() {
        assertEquals(2, parseOne("Naproxen 250 mg\nTake 1 tablet every 12 hours").timesPerDay)
        assertEquals(3, parseOne("Codeine 30 mg\nTake 1 tablet every 8 hours").timesPerDay)
    }

    @Test
    fun `at night and in the morning place the single dose`() {
        val night = parseOne("Atorvastatin 20 mg\nTake 1 tablet at night")
        assertEquals(1, night.timesPerDay)
        assertEquals(listOf(LocalTime.of(21, 0)), night.suggestedTimes)

        val morning = parseOne("Levothyroxine 50 mcg\nTake 1 tablet in the morning")
        assertEquals(listOf(LocalTime.of(9, 0)), morning.suggestedTimes)
    }

    @Test
    fun `as needed has no times and no frequency`() {
        val medicine = parseOne("Salbutamol 100 mcg\nTake 2 puffs as needed")
        assertTrue(medicine.asNeeded)
        assertNull(medicine.timesPerDay)
        assertTrue(medicine.suggestedTimes.isEmpty())
        assertEquals(MedicationForm.INHALER, medicine.form)
    }

    @Test
    fun `prn is recognised as as-needed`() {
        assertTrue(parseOne("Paracetamol 500 mg\nTake 2 tablets PRN").asNeeded)
    }

    @Test
    fun `half a tablet becomes the half-pill type`() {
        val medicine = parseOne("Bisoprolol 2.5 mg\nTake half a tablet once daily")
        assertEquals(MedicationForm.HALF_TABLET, medicine.form)
        assertEquals(1, medicine.countPerDose)
    }

    @Test
    fun `liquids are recognised from the directions and the unit`() {
        assertEquals(
            MedicationForm.LIQUID,
            parseOne("Lactulose 10 g\nTake 15 ml twice daily").form,
        )
        assertEquals(
            MedicationForm.LIQUID,
            parseOne("Oral solution 5 ml\nTake 5 ml once daily").form,
        )
    }

    @Test
    fun `written numbers are read`() {
        assertEquals(2, parseOne("Metformin 500 mg\nTake two tablets twice daily").countPerDose)
        assertEquals(1, parseOne("Metformin 500 mg\nTake one tablet daily").countPerDose)
    }

    @Test
    fun `quantity dispensed becomes the pack size`() {
        assertEquals(56, parseOne("Metformin 500 mg Qty: 56\nTake 1 tablet twice daily").quantity)
        assertEquals(30, parseOne("Ramipril 5 mg #30\nTake 1 tablet daily").quantity)
    }

    @Test
    fun `no stated frequency is treated as taken when needed`() {
        val medicine = parseOne("Metformin 500 mg")
        assertEquals(PrescriptionParser.Confidence.LOW, medicine.confidence)
        assertNull(medicine.timesPerDay)
        assertEquals(1, medicine.countPerDose)
        assertTrue(
            "a label that never says how often must not become a daily schedule",
            medicine.asNeeded,
        )
        assertTrue(medicine.notes.any { it.contains("Dose not stated") })
        assertTrue(medicine.notes.any { it.contains("taken when needed") })
    }

    @Test
    fun `pharmacy letterhead and patient details are ignored`() {
        val text = """
            Boots Pharmacy, 12 High Street
            Tel: 0161 496 0000
            Patient: Marita W   DOB: 01/01/1960
            Prescriber: Dr A Smith
            Metformin 500 mg
            Take 1 tablet twice daily
        """.trimIndent()
        val result = PrescriptionParser.parse(text)
        assertEquals(1, result.medicines.size)
        assertEquals("Metformin", result.medicines.single().name)
    }

    @Test
    fun `a numbered list keeps the medicine name clean`() {
        assertEquals("Metformin", parseOne("1. Metformin 500 mg\nTake 1 tablet daily").name)
        assertEquals("Metformin", parseOne("- Metformin 500 mg\nTake 1 tablet daily").name)
    }

    @Test
    fun `several medicines are read from one document`() {
        val text = """
            Metformin 500 mg
            Take 2 tablets twice daily
            Ramipril 5 mg
            Take 1 tablet in the morning
            Atorvastatin 20 mg
            Take 1 tablet at night
        """.trimIndent()
        val result = PrescriptionParser.parse(text)
        assertEquals(3, result.medicines.size)
        assertEquals(listOf("Metformin", "Ramipril", "Atorvastatin"), result.medicines.map { it.name })
        assertTrue(result.medicines.all { it.confidence == PrescriptionParser.Confidence.HIGH })
    }

    @Test
    fun `the same medicine listed twice appears once`() {
        val text = "Metformin 500 mg\nTake 1 tablet daily\nMetformin 500 mg\nTake 1 tablet daily"
        assertEquals(1, PrescriptionParser.parse(text).medicines.size)
    }

    @Test
    fun `an empty or image-only document says so instead of failing silently`() {
        val result = PrescriptionParser.parse("")
        assertTrue(result.isEmpty)
        assertTrue(result.warnings.single().contains("scan"))
    }

    @Test
    fun `a document with no medicines warns rather than inventing one`() {
        val result = PrescriptionParser.parse("Appointment reminder\nPlease arrive 10 minutes early")
        assertTrue(result.isEmpty)
        assertTrue(result.warnings.any { it.contains("No medicines were recognised") })
    }

    @Test
    fun `anything only partly understood is surfaced for checking`() {
        val result = PrescriptionParser.parse("Metformin 500 mg\nRamipril 5 mg\nTake 1 tablet daily")
        assertTrue(result.needsAttention.isNotEmpty())
        assertTrue(result.warnings.any { it.contains("Check every one against the label") })
    }

    @Test
    fun `units are normalised so the strength reads consistently`() {
        assertEquals("500 mg", parseOne("Metformin 500mg\nTake 1 tablet daily").strength)
        assertEquals("50 mcg", parseOne("Levothyroxine 50 micrograms\nTake 1 daily").strength)
        assertEquals("2.5 mg", parseOne("Ramipril 2,5 mg\nTake 1 tablet daily").strength)
    }

    @Test
    fun `a decimal strength is not mistaken for the dose count`() {
        val medicine = parseOne("Ramipril 2.5 mg\nTake 2 tablets once daily")
        assertEquals("2.5 mg", medicine.strength)
        assertEquals(2, medicine.countPerDose)
    }

    @Test
    fun `nothing is returned as a dose time for an as-needed medicine`() {
        val result = PrescriptionParser.parse("Paracetamol 500 mg\nTake 2 tablets as needed")
        assertFalse(result.isEmpty)
        assertTrue(result.medicines.single().suggestedTimes.isEmpty())
    }
}
