package com.pillcheck

import com.pillcheck.vision.CheckMessages
import com.pillcheck.vision.PillMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The retake copy from the spec's table. They read these, so they are tested. */
class CheckMessagesTest {

    private fun expect(medId: String, count: Int, name: String) =
        PillMatcher.Expectation(medId, count, name)

    private fun found(medId: String?) = PillMatcher.Identification(medId, 0.05f, 0.9f)

    private val names = mapOf("a" to "Med A", "b" to "Med B", "c" to "Med C", "d" to "Med D")

    @Test
    fun `a match has nothing to say`() {
        val comparison = PillMatcher.compare(listOf(expect("a", 1, "Med A")), listOf(found("a")))
        assertNull(CheckMessages.forComparison(comparison, names))
    }

    @Test
    fun `too few names only the medicine that is not there`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 3, "Med A"), expect("b", 1, "Med B")),
            identifications = listOf(found("a"), found("a"), found("a")),
        )
        assertEquals(
            "Med B not found.",
            CheckMessages.forComparison(comparison, names),
        )
    }

    @Test
    fun `too many says how many too many`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 1, "Med A"), expect("c", 1, "Med C")),
            identifications = listOf(found("a"), found("c"), found("c")),
        )
        assertEquals(
            "1 pill too many.",
            CheckMessages.forComparison(comparison, names),
        )
    }

    @Test
    fun `a wrong medicine names the one that is unaccounted for`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 1, "Med A")),
            identifications = listOf(found("a"), found("d")),
        )
        assertEquals(
            "Med D is not part of this dose.",
            CheckMessages.forComparison(comparison, names),
        )
    }

    @Test
    fun `an unknown medicine says it was not recognised`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A")),
            identifications = listOf(found("a"), found(null)),
        )
        assertEquals(
            "1 pill not recognised.",
            CheckMessages.forComparison(comparison, names),
        )
    }

    @Test
    fun `two unknown pills are pluralised`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A")),
            identifications = listOf(found(null), found(null)),
        )
        assertTrue(CheckMessages.forComparison(comparison, names)!!.startsWith("2 pills"))
    }

    @Test
    fun `nothing found blames the surface, not the person`() {
        val comparison = PillMatcher.compare(
            expected = listOf(expect("a", 2, "Med A")),
            identifications = emptyList(),
        )
        assertEquals(CheckMessages.NOTHING_FOUND, CheckMessages.forComparison(comparison, names))
    }

    @Test
    fun `the partial text lists what was not taken`() {
        assertEquals(
            "Med B",
            CheckMessages.notTakenList(
                expectedCounts = mapOf("a" to 2, "b" to 1),
                takenCounts = mapOf("a" to 2, "b" to 0),
                namesById = names,
            ),
        )
        assertEquals(
            "1 × Med A",
            CheckMessages.notTakenList(
                expectedCounts = mapOf("a" to 2),
                takenCounts = mapOf("a" to 1),
                namesById = names,
            ),
        )
    }
}
