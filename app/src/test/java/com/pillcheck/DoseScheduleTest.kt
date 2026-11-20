package com.pillcheck

import com.pillcheck.domain.DoseSchedule
import com.pillcheck.domain.MedicineType
import com.pillcheck.domain.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class DoseScheduleTest {

    private fun med(
        name: String = "Med",
        countPerDose: Int = 1,
        timesPerDay: Int? = 1,
        asNeeded: Boolean = false,
        splitCounts: List<Int>? = null,
    ) = PrescriptionParser.ParsedMedicine(
        name = name,
        strength = "1 mg",
        form = MedicineType.PILL,
        countPerDose = countPerDose,
        splitCounts = splitCounts,
        timesPerDay = timesPerDay,
        suggestedTimes = emptyList(),
        quantity = null,
        asNeeded = asNeeded,
        sourceLine = name,
        confidence = PrescriptionParser.Confidence.HIGH,
    )

    @Test
    fun `once a day is nine in the morning`() {
        assertEquals(listOf(LocalTime.of(9, 0)), DoseSchedule.timesFor(1))
    }

    @Test
    fun `twice a day is nine and nine`() {
        assertEquals(
            listOf(LocalTime.of(9, 0), LocalTime.of(21, 0)),
            DoseSchedule.timesFor(2),
        )
    }

    @Test
    fun `three times a day divides the day evenly`() {
        assertEquals(
            listOf(LocalTime.of(9, 0), LocalTime.of(17, 0), LocalTime.of(1, 0)),
            DoseSchedule.timesFor(3),
        )
    }

    @Test
    fun `four times a day is every six hours`() {
        assertEquals(
            listOf(
                LocalTime.of(9, 0),
                LocalTime.of(15, 0),
                LocalTime.of(21, 0),
                LocalTime.of(3, 0),
            ),
            DoseSchedule.timesFor(4),
        )
    }

    @Test
    fun `a configured first dose carries every other time with it`() {
        assertEquals(
            listOf(LocalTime.of(7, 30), LocalTime.of(19, 30)),
            DoseSchedule.timesFor(2, LocalTime.of(7, 30)),
        )
    }

    @Test
    fun `no doses means no times`() {
        assertEquals(emptyList<LocalTime>(), DoseSchedule.timesFor(0))
    }

    @Test
    fun `an ordinary medicine repeats the same amount`() {
        assertEquals(listOf(2, 2), DoseSchedule.countsFor(med(countPerDose = 2, timesPerDay = 2)))
    }

    @Test
    fun `a split direction keeps its two different amounts`() {
        val split = med(countPerDose = 1, timesPerDay = 2, splitCounts = listOf(1, 2))
        assertEquals(listOf(1, 2), DoseSchedule.countsFor(split))
    }

    @Test
    fun `a split dose is never flattened to one amount`() {
        val split = med(countPerDose = 1, timesPerDay = 2, splitCounts = listOf(1, 2))
        val counts = DoseSchedule.countsFor(split)
        assertEquals(3, counts.sum())
        assertFalse("dose one must not equal dose two", counts[0] == counts[1])
    }

    @Test
    fun `as needed starts unchecked`() {
        assertFalse(DoseSchedule.includedByDefault(med(asNeeded = true, timesPerDay = null)))
    }

    @Test
    fun `an unreadable frequency starts unchecked`() {
        assertFalse(DoseSchedule.includedByDefault(med(timesPerDay = null)))
    }

    @Test
    fun `a daily medicine starts checked`() {
        assertTrue(DoseSchedule.includedByDefault(med(timesPerDay = 2)))
    }

    @Test
    fun `the most frequent come first and the as-needed sink`() {
        val ordered = DoseSchedule.order(
            listOf(
                med(name = "Occasional", timesPerDay = null, asNeeded = true),
                med(name = "Once", timesPerDay = 1),
                med(name = "Thrice", timesPerDay = 3),
                med(name = "Unknown", timesPerDay = null),
            ),
        ).map { it.name }
        assertEquals(listOf("Thrice", "Once", "Occasional", "Unknown"), ordered)
    }
}
