package com.dosed

import com.dosed.domain.CaregiverMessages
import com.dosed.domain.DoseStatus
import com.dosed.domain.WeekInReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The week that goes in the caregiver's text.
 *
 * The wording is the thing under test. It is read once, on a phone, by somebody deciding whether
 * to telephone, and it is the only part of this app that cannot be corrected after the fact.
 */
class WeekInReviewTest {

    @Test
    fun `a clean week says so`() {
        val tally = WeekInReview.of(List(14) { DoseStatus.TAKEN })

        assertEquals(
            "In the past week Marita took all meds on time.",
            WeekInReview.sentence("Marita", tally),
        )
    }

    /** A manual review is a dose taken: the person looked at the pills and said they were right. */
    @Test
    fun `a reviewed dose is still on time`() {
        val tally = WeekInReview.of(
            listOf(DoseStatus.TAKEN, DoseStatus.CLEARED_BY_HAND),
        )

        assertEquals(WeekInReview.Tally(onTime = 2), tally)
        assertTrue(WeekInReview.sentence("Marita", tally)!!.contains("all meds on time"))
    }

    @Test
    fun `a mixed week counts both ways`() {
        val tally = WeekInReview.of(
            List(5) { DoseStatus.MISSED } + List(5) { DoseStatus.TAKEN },
        )

        assertEquals(
            "Marita missed 5 doses and took 5 on time over the past week.",
            WeekInReview.sentence("Marita", tally),
        )
    }

    @Test
    fun `one missed dose is one dose`() {
        val tally = WeekInReview.of(listOf(DoseStatus.MISSED) + List(20) { DoseStatus.TAKEN })

        assertEquals(
            "Marita missed 1 dose and took 20 on time over the past week.",
            WeekInReview.sentence("Marita", tally),
        )
    }

    /** Nothing on time is said in words, never as "took 0 on time". */
    @Test
    fun `a week with nothing on time says none`() {
        val tally = WeekInReview.of(List(3) { DoseStatus.MISSED })

        assertEquals(
            "Marita missed 3 doses and took none on time over the past week.",
            WeekInReview.sentence("Marita", tally),
        )
    }

    /**
     * A dose recorded late is neither missed nor on time, so it is its own clause.
     *
     * Rolling it into either would be a false statement in the one message that has to be true.
     */
    @Test
    fun `a dose recorded late is counted apart`() {
        val tally = WeekInReview.of(
            listOf(DoseStatus.MISSED, DoseStatus.RECORDED_LATE) + List(18) { DoseStatus.TAKEN },
        )

        assertEquals(
            "Marita missed 1 dose, took 1 late, and took 18 on time over the past week.",
            WeekInReview.sentence("Marita", tally),
        )
    }

    /** A first-week user who misses a dose is not told they took none out of none. */
    @Test
    fun `an empty log has no sentence`() {
        assertNull(WeekInReview.sentence("Marita", WeekInReview.of(emptyList())))
        assertNull(WeekInReview.sentence("Marita", null))
        // An open dose is not settled, so it is in neither bucket.
        assertNull(WeekInReview.sentence("Marita", WeekInReview.of(listOf(DoseStatus.OPEN))))
    }

    @Test
    fun `the missed text leads with the alert and the name`() {
        val body = CaregiverMessages.doseMissed(
            name = "Marita",
            doseTime = "9:00 AM",
            week = WeekInReview.of(List(5) { DoseStatus.MISSED } + List(5) { DoseStatus.TAKEN }),
        )

        assertEquals(
            "Marita: 9:00 AM dose missed. Marita missed 5 doses and took 5 on time over the " +
                "past week.",
            body,
        )
    }

    @Test
    fun `the missed text is whole without a week`() {
        assertEquals(
            "Marita: 9:00 AM dose missed.",
            CaregiverMessages.doseMissed(name = "Marita", doseTime = "9:00 AM"),
        )
    }

    /**
     * The help request, which is the person's own doing rather than the app's.
     *
     * It leads with the name like the rest, and it says which dose, so the answer can be
     * specific rather than "which one?" (user, 2026-12-05).
     */
    @Test
    fun `the assistance request names the person and the dose`() {
        assertEquals(
            "Marita has requested assistance with 9:00 AM dosage.",
            CaregiverMessages.requestedAssistance(name = "Marita", doseTime = "9:00 AM"),
        )
    }

    /** With no name on record it is still a sentence, which is all the fallback is for. */
    @Test
    fun `the assistance request survives a blank name`() {
        assertEquals(
            "Your person has requested assistance with 9:00 AM dosage.",
            CaregiverMessages.requestedAssistance(name = "", doseTime = "9:00 AM"),
        )
    }

    /** What the check said follows the request, because it is what the photograph is of. */
    @Test
    fun `the assistance request carries what the check said`() {
        assertEquals(
            "Marita has requested assistance with 9:00 AM dosage. Metformin missing.",
            CaregiverMessages.requestedAssistance(
                name = "Marita",
                doseTime = "9:00 AM",
                problem = "Metformin missing.",
            ),
        )
    }

    /** Seven days, as milliseconds, since that is what the query is given. */
    @Test
    fun `the window is seven days`() {
        assertEquals(7, WeekInReview.DAYS)
        assertEquals(604_800_000L, WeekInReview.MILLIS)
    }
}
