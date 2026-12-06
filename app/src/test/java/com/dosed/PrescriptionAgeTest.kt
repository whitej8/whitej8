package com.dosed

import com.dosed.domain.MedicationForm
import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Telling a current prescription from a finished one, using what a pharmacy export carries.
 *
 * This is the one part of import where being wrong means either a missed dose or a reminder for a
 * medicine nobody takes any more, and the blocks here are shaped like the real thing: the
 * dispensing detail sits several lines below the medicine, past the brand name and the refill
 * wording.
 *
 * Ported from the previous build's suite, which was the only coverage prescription dating had.
 */
class PrescriptionAgeTest {

    private val today = LocalDate.of(2026, 11, 19)

    private fun dated(
        expiredOn: LocalDate? = null,
        prescribedOn: LocalDate? = null,
        daySupply: Int? = null,
        refills: Int? = null,
        refillsUntil: LocalDate? = null,
    ) = PrescriptionParser.ParsedMedicine(
        name = "Med",
        strength = "1 mg",
        form = MedicationForm.TABLET,
        countPerDose = 1,
        timesPerDay = 1,
        suggestedTimes = emptyList(),
        quantity = null,
        asNeeded = false,
        sourceLine = "Med 1 mg",
        confidence = PrescriptionParser.Confidence.HIGH,
        expiredOn = expiredOn,
        prescribedOn = prescribedOn,
        daySupply = daySupply,
        refills = refills,
        refillsUntil = refillsUntil,
    )

    @Test
    fun `an expiry date in the past is taken at its word`() {
        val medicine = dated(expiredOn = LocalDate.of(2024, 5, 8))

        assertTrue(medicine.looksFinished(today))
        assertEquals("Prescription expired 8 May 2024", medicine.finishedReason(today))
    }

    @Test
    fun `a lapsed refill date is left to the supply arithmetic`() {
        // Not finished on its own: without it there is nothing here but a date and a bottle
        // size, and the generous margin below is what decides. A chronic medicine renewed
        // without the export saying so looks exactly like this (user, 2026-12-02).
        val recent = dated(
            prescribedOn = LocalDate.of(2026, 9, 1),
            daySupply = 30,
            refills = 0,
            refillsUntil = LocalDate.of(2026, 11, 1),
        )
        assertFalse(recent.looksFinished(today))
        assertNull(recent.endsOn())

        // Years past its supply, refills long lapsed: finished by the arithmetic, not by the
        // refill line.
        val old = dated(
            prescribedOn = LocalDate.of(2023, 1, 1),
            daySupply = 30,
            refills = 0,
            refillsUntil = LocalDate.of(2023, 4, 1),
        )
        assertTrue(old.looksFinished(today))
    }

    @Test
    fun `refills that have not lapsed outrank the supply arithmetic`() {
        // One 90 day bottle written a year ago would look spent, but the refills say otherwise.
        val medicine = dated(
            prescribedOn = LocalDate.of(2025, 12, 1),
            daySupply = 90,
            refills = 3,
            refillsUntil = LocalDate.of(2026, 12, 1),
        )

        assertFalse(medicine.looksFinished(today))
    }

    @Test
    fun `an old single bottle is finished`() {
        val medicine = dated(prescribedOn = LocalDate.of(2024, 7, 20), daySupply = 30)

        assertTrue(medicine.looksFinished(today))
        assertEquals("Prescribed 20 Jul 2024, 30 day supply", medicine.finishedReason(today))
    }

    @Test
    fun `a recently lapsed supply is left alone rather than dropped`() {
        // Wrongly dropping something current is worse than leaving a stale one on the screen for
        // the user to delete, so the margin past a spent supply is deliberately generous.
        val medicine = dated(prescribedOn = LocalDate.of(2026, 5, 20), daySupply = 90)

        assertFalse(medicine.looksFinished(today))
    }

    @Test
    fun `no dates at all means no opinion`() {
        assertFalse(dated().looksFinished(today))
    }

    @Test
    fun `an expired prescription is left out of the import`() {
        val result = PrescriptionParser.parse(
            """
            levothyroxine 25 mcg tablet
            Commonly known as: Synthroid
            Take 1 tablet (25 mcg) by mouth before breakfast.
            Prescription expired on May 8, 2024.
            Prescription Details
            Prescribed May 9, 2023
            Day supply 30
            levETIRAcetam 1,000 mg tablet
            Commonly known as: Keppra
            Take 2 tablets (2,000 mg) by mouth twice daily.
            3 refills before December 1, 2026
            Prescription Details
            Prescribed December 1, 2025
            Day supply 90
            """.trimIndent(),
            today,
        )

        // Left out entirely, not imported and switched off (SPEC.md section 7), and skipped
        // quietly: an expired prescription is not a medicine, so it is not news either
        // (user, 2026-11-29).
        assertEquals(listOf("levETIRAcetam"), result.medicines.map { it.name })
        assertFalse(result.warnings.toString(), result.warnings.any { it.contains("expired") })
    }
}
