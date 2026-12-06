package com.dosed

import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Four bottle labels, as a photograph of one actually reads.
 *
 * A pharmacy export is laid out by a computer. A label is laid out by whatever fits on a curved
 * bottle, and the two layouts that broke it were found by photographing real ones: the sig
 * printed ABOVE the drug name, and the name wrapping onto the line above its strength. Both
 * failed quietly, which is the part that mattered: one imported as as-needed with no frequency,
 * the other produced no medicine at all (user, 2026-12-04).
 *
 * The supplement case is here to pin down what the parser is NOT expected to do. A tub carries a
 * name and nothing else, so nothing can be parsed from it, and the screen falls back to the
 * largest line of type as a name to correct. That fallback is in `LabelOcr`, because it needs the
 * height of the text, which a string does not carry.
 */
class BottleLabelTest {

    private val today = LocalDate.of(2026, 12, 4)

    private fun parse(text: String) = PrescriptionParser.parse(text, today = today)

    @Test
    fun `the sig printed above the name is still this medicine's sig`() {
        val result = parse(
            """
            CVS/pharmacy
            1234 MAIN ST ANYTOWN VA 22401
            (540) 555-0199
            Rx 7654321-01
            DOE, JOHN
            TAKE 1 TABLET BY MOUTH TWICE DAILY
            LEVETIRACETAM 1000 MG TABLET
            Qty: 60 Refills: 2
            Filled 11/15/26
            """.trimIndent(),
        )

        val medicine = result.medicines.single()
        assertEquals("LEVETIRACETAM", medicine.name)
        assertEquals("1000 mg", medicine.strength)
        // The whole point: twice daily was read, so this is not as-needed.
        assertEquals(2, medicine.timesPerDay)
        assertFalse(medicine.asNeeded)
    }

    @Test
    fun `a name wrapped above its strength is one medicine`() {
        val result = parse(
            """
            LAMOTRIGINE
            150 MG TABLET
            TAKE 1 TABLET BY MOUTH TWICE DAILY
            """.trimIndent(),
        )

        val medicine = result.medicines.single()
        assertEquals("LAMOTRIGINE", medicine.name)
        assertEquals("150 mg", medicine.strength)
        assertEquals(2, medicine.timesPerDay)
        // Both halves are kept, because that is what they check against the label.
        assertTrue(medicine.sourceLine, medicine.sourceLine.contains("LAMOTRIGINE"))
        assertTrue(medicine.sourceLine, medicine.sourceLine.contains("150 MG"))
    }

    @Test
    fun `a bracketed equivalent dose still reads as a wrapped strength`() {
        val result = parse(
            """
            NATURE MADE
            VITAMIN D3
            50 mcg (2000 IU)
            SOFTGELS
            250 COUNT
            """.trimIndent(),
        )

        val medicine = result.medicines.single()
        assertEquals("VITAMIN D3", medicine.name)
        assertEquals("50 mcg", medicine.strength)
        // No directions anywhere on a tub, so there is no frequency to claim.
        assertNull(medicine.timesPerDay)
        assertEquals(PrescriptionParser.Confidence.LOW, medicine.confidence)
    }

    @Test
    fun `the sig below the name is unchanged by any of this`() {
        val result = parse(
            """
            WALGREENS
            Rx# 1234567
            ONDANSETRON 4 MG TABLET
            TAKE 1 TABLET BY MOUTH EVERY 8 HOURS AS NEEDED FOR NAUSEA
            QTY 20 NO REFILLS
            """.trimIndent(),
        )

        val medicine = result.medicines.single()
        assertEquals("ONDANSETRON", medicine.name)
        assertEquals("4 mg", medicine.strength)
        assertTrue(medicine.asNeeded)
    }

    @Test
    fun `one sig between two names belongs to only one of them`() {
        // The lookbehind could otherwise hand the same directions to the medicine below as well
        // as the medicine above, and one of the two would get a dose nobody prescribed.
        val result = parse(
            """
            METFORMIN 500 MG TABLET
            TAKE 1 TABLET BY MOUTH TWICE DAILY
            ATORVASTATIN 20 MG TABLET
            """.trimIndent(),
        )

        assertEquals(2, result.medicines.size)
        val metformin = result.medicines.first { it.name == "METFORMIN" }
        val atorvastatin = result.medicines.first { it.name == "ATORVASTATIN" }
        assertEquals(2, metformin.timesPerDay)
        assertNull(atorvastatin.timesPerDay)
    }

    @Test
    fun `a line of plain prose is still not a medicine`() {
        val result = parse(
            """
            Keep out of reach of children.
            Store below 25 C.
            """.trimIndent(),
        )

        assertTrue(result.medicines.toString(), result.medicines.isEmpty())
    }
}
