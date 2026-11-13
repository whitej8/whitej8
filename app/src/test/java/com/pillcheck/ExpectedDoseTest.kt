package com.pillcheck

import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.ExpectedDose
import com.pillcheck.domain.Medication
import com.pillcheck.domain.MissedHandling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalTime

class ExpectedDoseTest {

    private val carryMed = Medication(
        id = "carry",
        name = "Med A",
        strength = "10 mg",
        missedHandling = MissedHandling.ADD_TO_NEXT,
    )
    private val skipMed = Medication(
        id = "skip",
        name = "Med B",
        strength = "5 mg",
        missedHandling = MissedHandling.SKIP,
    )
    private val meds = mapOf(carryMed.id to carryMed, skipMed.id to skipMed)

    private val slot = DoseSlot(
        id = "evening",
        timeOfDay = LocalTime.of(21, 0),
        items = listOf(DoseItem("carry", 1), DoseItem("skip", 2)),
    )

    private val morningAt: Instant = Instant.parse("2026-11-16T14:00:00Z")
    private val eveningAt: Instant = Instant.parse("2026-11-17T02:00:00Z")

    private fun missedMorning(
        carryTaken: Int = 0,
        skipTaken: Int = 0,
        status: DoseStatus = DoseStatus.MISSED,
    ): DoseEvent {
        val lines = listOf(
            DoseLine("carry", prescribed = 1, taken = carryTaken),
            DoseLine("skip", prescribed = 2, taken = skipTaken),
        )
        val event = DoseEvent(
            id = DoseEvent.idFor("morning", morningAt),
            slotId = "morning",
            scheduledAt = morningAt,
            lines = lines,
            closedAt = morningAt,
        )
        assertEquals(status, event.status)
        return event
    }

    @Test
    fun `with no previous dose the expectation is just the prescription`() {
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, previousEvent = null)
        assertEquals(3, expectation.totalCount)
        assertNull(expectation.carriedFromEvent)
        assertTrue(expectation.carriedLines.isEmpty())
    }

    @Test
    fun `a missed dose carries forward only the medicines set to add to next`() {
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, missedMorning())
        // 1 carried + 1 prescribed of Med A, plus 2 of Med B which is set to skip.
        assertEquals(4, expectation.totalCount)
        assertEquals(2, expectation.lines.first { it.medId == "carry" }.count)
        assertEquals(2, expectation.lines.first { it.medId == "skip" }.count)
        assertEquals(morningAt, expectation.lines.first { it.medId == "carry" }.carriedFrom)
    }

    @Test
    fun `medicines left out of a partial dose do not carry forward`() {
        val partial = missedMorning(carryTaken = 0, skipTaken = 1, status = DoseStatus.PARTIAL)
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, partial)
        assertEquals(3, expectation.totalCount)
        assertTrue(expectation.carriedLines.isEmpty())
    }

    @Test
    fun `a dose that was taken carries nothing`() {
        val taken = missedMorning(carryTaken = 1, skipTaken = 2, status = DoseStatus.TAKEN)
        assertTrue(ExpectedDose.carryOver(taken, meds).isEmpty())
    }

    @Test
    fun `the camera summary reads the way the spec writes it`() {
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, previousEvent = null)
        assertEquals("1 × Med A 10 mg, 2 × Med B 5 mg", expectation.summary)
    }

    @Test
    fun `a full photo credits this dose and the missed dose separately`() {
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, missedMorning())
        val takenAt = Instant.parse("2026-11-17T02:05:00Z")
        val distribution = ExpectedDose.distribute(
            expectation = expectation,
            taken = mapOf("carry" to 2, "skip" to 2),
            takenAt = takenAt,
        )
        val ownCarry = distribution.own.first { it.medId == "carry" }
        assertEquals(1, ownCarry.prescribed)
        assertEquals(1, ownCarry.taken)
        val carried = distribution.carried.single()
        assertEquals("carry", carried.medId)
        assertEquals(1, carried.prescribed)
        assertEquals(1, carried.taken)
        assertEquals(takenAt, carried.takenAt)
    }

    @Test
    fun `a short photo satisfies today's dose before yesterday's missed one`() {
        val expectation = ExpectedDose.compute(slot, eveningAt, meds, missedMorning())
        val distribution = ExpectedDose.distribute(
            expectation = expectation,
            taken = mapOf("carry" to 1, "skip" to 2),
            takenAt = eveningAt,
        )
        assertEquals(1, distribution.own.first { it.medId == "carry" }.taken)
        assertEquals(0, distribution.carried.single().taken)
        assertNull(distribution.carried.single().takenAt)
    }

    @Test
    fun `an inactive medicine drops out of the expectation`() {
        val inactive = meds + ("skip" to skipMed.copy(active = false))
        val expectation = ExpectedDose.compute(slot, eveningAt, inactive, previousEvent = null)
        assertEquals(1, expectation.lines.size)
        assertEquals("carry", expectation.lines.single().medId)
    }

    @Test
    fun `dose status is derived from the lines, not stored`() {
        assertEquals(DoseStatus.MISSED, missedMorning().status)
        assertEquals(
            DoseStatus.PARTIAL,
            missedMorning(carryTaken = 1, status = DoseStatus.PARTIAL).status,
        )
        assertEquals(
            DoseStatus.TAKEN,
            missedMorning(carryTaken = 1, skipTaken = 2, status = DoseStatus.TAKEN).status,
        )
    }

    @Test
    fun `alert delay floor is 15 minutes because of the Doze limit`() {
        assertEquals(15, AppSettings.clampAlertDelay(0))
        assertEquals(15, AppSettings.clampAlertDelay(5))
        assertEquals(15, AppSettings.clampAlertDelay(17))
        assertEquals(30, AppSettings().alertDelayMinutes)
        assertEquals(240, AppSettings.clampAlertDelay(10_000))
    }
}
