package com.dosed

import com.dosed.domain.PrescriptionParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * An expired prescription never becomes a medicine, and nothing is said about it.
 *
 * It is skipped the way a blank line is skipped: the review screen lists what is being imported
 * and nothing else (user, 2026-11-29).
 *
 * What counts as expired is the other half of the rule, and it is narrow on purpose: the export
 * saying "Prescription expired on ..." and nothing else. A refill line that has lapsed is a
 * pharmacy matter rather than a finished course, and it is tested here as a medicine that still
 * imports (user, 2026-12-02).
 */
class ExpiredImportTest {

    /** Fixed, so what gets dropped is this rule rather than the day the suite happens to run. */
    private val today = LocalDate.of(2026, 12, 2)

    private fun parse(text: String) = PrescriptionParser.parse(text, today)

    @Test
    fun `a prescription with a stated expiry in the past is not imported`() {
        val result = parse(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
            Prescription expired on ${shown(today.minusMonths(2))}.
            """.trimIndent(),
        )

        assertFalse(
            result.medicines.joinToString { it.name },
            result.medicines.any { it.name.contains("METFORMIN", ignoreCase = true) },
        )
    }

    @Test
    fun `nothing is said about the one that was skipped`() {
        val result = parse(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
            Prescription expired on ${shown(today.minusMonths(2))}.
            """.trimIndent(),
        )

        // Skipped the way a blank line is skipped: it is not a medicine, so it is not news.
        assertFalse(
            result.warnings.toString(),
            result.warnings.any { it.contains("METFORMIN", ignoreCase = true) },
        )
        assertFalse(
            result.warnings.toString(),
            result.warnings.any { it.contains("expired", ignoreCase = true) },
        )
    }

    @Test
    fun `a prescription whose refills lapsed yesterday is still imported`() {
        // The line that made a real export import nothing at all. "0 refills before" a date
        // just past means the pharmacy needs a new authorisation to fill it again; it does not
        // mean the medicine was stopped, and a medication list carries that line under every
        // medicine printed below it. Ending a course on it stops reminders for a whole list on
        // one morning, silently, which is the one failure the app cannot have.
        val result = parse(
            """
            METFORMIN HCL ER 500 MG TABS
            Take 1 tablet by mouth twice daily with meals
            0 refills before ${shown(today.minusDays(1))}
            """.trimIndent(),
        )

        assertTrue(
            result.warnings.toString(),
            result.medicines.any { it.name.contains("METFORMIN", ignoreCase = true) },
        )
    }

    @Test
    fun `a prescription that lapses in the future is imported`() {
        val result = parse(
            """
            LISINOPRIL 10 MG TABS
            Take 1 tablet by mouth daily
            3 refills before ${shown(today.plusMonths(6))}
            """.trimIndent(),
        )

        assertTrue(
            result.warnings.toString(),
            result.medicines.any { it.name.contains("LISINOPRIL", ignoreCase = true) },
        )
    }

    @Test
    fun `a prescription with no date at all is imported, because nothing says it ended`() {
        val result = parse(
            """
            ATORVASTATIN CALCIUM 20 MG TABS
            Take 2 tablets by mouth at bedtime
            """.trimIndent(),
        )

        assertTrue(
            result.warnings.toString(),
            result.medicines.any { it.name.contains("ATORVASTATIN", ignoreCase = true) },
        )
    }

    /** The format the exports use: "December 1, 2026". */
    private fun shown(date: LocalDate): String =
        DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US).format(date)
}
