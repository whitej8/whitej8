package com.pillcheck

import com.pillcheck.data.local.DayMask
import com.pillcheck.domain.HouseholdSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek

class HouseholdSettingsTest {

    @Test
    fun `alert delay is clamped to 5 to 240 in 5 minute steps`() {
        assertEquals(5, HouseholdSettings.clampAlertDelay(0))
        assertEquals(5, HouseholdSettings.clampAlertDelay(-10))
        assertEquals(5, HouseholdSettings.clampAlertDelay(7))
        assertEquals(30, HouseholdSettings.clampAlertDelay(32))
        assertEquals(35, HouseholdSettings.clampAlertDelay(35))
        assertEquals(240, HouseholdSettings.clampAlertDelay(1_000))
    }

    @Test
    fun `default delay is 30 minutes`() {
        assertEquals(30, HouseholdSettings().alertDelayMinutes)
        assertEquals(30, HouseholdSettings().alertDelay.toMinutes().toInt())
    }

    @Test
    fun `day mask round-trips`() {
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY)
        assertEquals(days, DayMask.decode(DayMask.encode(days)))
        assertEquals(DayOfWeek.entries.toSet(), DayMask.decode(DayMask.ALL))
        assertEquals(emptySet<DayOfWeek>(), DayMask.decode(0))
    }
}
