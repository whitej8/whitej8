package com.pillcheck

import com.pillcheck.data.local.MatchDetailCodec
import com.pillcheck.data.repo.summarizeMismatch
import com.pillcheck.domain.PillMatchDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json is an Android class, so this one needs Robolectric. */
@RunWith(RobolectricTestRunner::class)
class MatchDetailCodecTest {

    @Test
    fun `round trips per-pill detail`() {
        val details = listOf(
            PillMatchDetail("med-a", "Metformin 500", 2, 1, PillMatchDetail.Verdict.MISSING),
            PillMatchDetail(null, null, 0, 1, PillMatchDetail.Verdict.UNKNOWN),
        )
        val decoded = MatchDetailCodec.decode(MatchDetailCodec.encode(details))
        assertEquals(details, decoded)
    }

    @Test
    fun `empty detail encodes to null and decodes back to empty`() {
        assertNull(MatchDetailCodec.encode(emptyList()))
        assertTrue(MatchDetailCodec.decode(null).isEmpty())
        assertTrue(MatchDetailCodec.decode("").isEmpty())
        assertTrue(MatchDetailCodec.decode("not json").isEmpty())
    }

    @Test
    fun `summary names counts, not pills, for a clean match`() {
        val clean = listOf(
            PillMatchDetail("med-a", "Metformin 500", 2, 2, PillMatchDetail.Verdict.MATCH),
        )
        assertNull(summarizeMismatch(clean))
    }

    @Test
    fun `summary reads the way the alert does`() {
        val details = listOf(
            PillMatchDetail("med-a", "Metformin 500", 2, 1, PillMatchDetail.Verdict.MISSING),
        )
        assertEquals("1 missing (Metformin 500)", summarizeMismatch(details))
    }

    @Test
    fun `summary counts extras and unknowns`() {
        val details = listOf(
            PillMatchDetail("med-a", "Metformin 500", 1, 2, PillMatchDetail.Verdict.EXTRA),
            PillMatchDetail(null, null, 0, 2, PillMatchDetail.Verdict.UNKNOWN),
        )
        assertEquals("1 extra (Metformin 500), 2 unknown", summarizeMismatch(details))
    }

    @Test
    fun `a lookalike count-only detail is not reported as a problem`() {
        val details = listOf(
            PillMatchDetail("med-a", "White 500 / White 250", 2, 2, PillMatchDetail.Verdict.COUNT_ONLY),
        )
        assertNull(summarizeMismatch(details))
    }
}
