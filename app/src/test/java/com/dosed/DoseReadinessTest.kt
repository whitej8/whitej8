package com.dosed

import com.dosed.domain.DoseReadiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What has to be true before a dose time is reminded about, and what becomes of one that is
 * already open when it is not.
 *
 * The app reported missed doses on a phone where setup had never been completed (user,
 * 2026-12-09). These are the rules that stop it.
 */
class DoseReadinessTest {

    @Test
    fun `an empty dose time is not ready`() {
        assertFalse(DoseReadiness.ready(medicines = 0, unphotographed = 0))
    }

    @Test
    fun `a dose time owing a photograph is not ready`() {
        assertFalse(DoseReadiness.ready(medicines = 3, unphotographed = 1))
    }

    @Test
    fun `medicines, all photographed, is ready`() {
        assertTrue(DoseReadiness.ready(medicines = 3, unphotographed = 0))
    }

    @Test
    fun `a dose that is not set up is discarded, not missed`() {
        // The whole point. A dose time with nothing in it cannot be cleared, so letting it reach
        // its cutoff writes a miss into a medical log for something that was never a dose.
        assertEquals(
            DoseReadiness.Closing.DISCARD,
            DoseReadiness.closing(slotReady = false, pastCutoff = true),
        )
    }

    @Test
    fun `a dose that is not set up is discarded before its cutoff too`() {
        // Not left lying open to close in a heap the moment setup is finished.
        assertEquals(
            DoseReadiness.Closing.DISCARD,
            DoseReadiness.closing(slotReady = false, pastCutoff = false),
        )
    }

    @Test
    fun `a real dose past its cutoff is still missed`() {
        // The invariant this must not break: a dose that can no longer be cleared closes, and
        // the caregiver is told.
        assertEquals(
            DoseReadiness.Closing.MISS,
            DoseReadiness.closing(slotReady = true, pastCutoff = true),
        )
    }

    @Test
    fun `a real dose inside its window is left alone`() {
        assertEquals(
            DoseReadiness.Closing.LEAVE_OPEN,
            DoseReadiness.closing(slotReady = true, pastCutoff = false),
        )
    }
}
