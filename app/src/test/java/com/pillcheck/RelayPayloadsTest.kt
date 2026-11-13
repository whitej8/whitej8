package com.pillcheck

import com.pillcheck.data.local.DayMask
import com.pillcheck.data.local.DoseEventEntity
import com.pillcheck.data.local.DoseSlotEntity
import com.pillcheck.data.local.DoseSlotItemEntity
import com.pillcheck.data.local.SlotWithItems
import com.pillcheck.data.remote.RelayPayloads
import com.pillcheck.domain.DoseStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The privacy guarantee of the whole design is "photos never leave her phone". These tests are
 * what keeps that true as the schema grows: the relay payload is allow-listed, and nothing that
 * is not on the list can appear in it.
 */
class RelayPayloadsTest {

    private val slot = SlotWithItems(
        slot = DoseSlotEntity(
            id = "slot-1",
            label = "Morning",
            minuteOfDay = 9 * 60,
            daysOfWeekMask = DayMask.ALL,
            earlyWindowMinutes = 60,
            alertDelayOverrideMinutes = null,
            hardDeadlineMinutes = 240,
            active = true,
            sortOrder = 0,
        ),
        items = listOf(
            DoseSlotItemEntity("slot-1", "med-a", 2),
            DoseSlotItemEntity("slot-1", "med-b", 2),
        ),
    )

    private val event = DoseEventEntity(
        id = "slot-1@1763294400000",
        slotId = "slot-1",
        scheduledAt = 1_763_294_400_000,
        status = DoseStatus.OVERRIDE.name,
        loggedAt = 1_763_297_220_000,
        deviceTime = 1_763_297_220_000,
        serverTime = null,
        nextAlarmAt = null,
        hardDeadlineAt = 1_763_308_800_000,
        homeArrivalAt = null,
        reason = "RAN_OUT",
        reasonNote = "pharmacy closed",
        matchDetailJson = """[{"medId":"med-a","expected":2,"detected":1,"verdict":"MISSING"}]""",
        photoUri = "file:///data/user/0/com.pillcheck/files/photos/doses/x.jpg",
        retakeCount = 1,
        synced = false,
    )

    @Test
    fun `event payload never carries the photo or the per-pill detail`() {
        val payload = RelayPayloads.event(event, shareMedNames = true, mismatchSummary = "1 missing")
        RelayPayloads.FORBIDDEN_KEYS.forEach { key ->
            assertFalse("payload leaked $key", payload.containsKey(key))
        }
        assertFalse(payload.values.any { it?.toString()?.contains("photos/doses") == true })
    }

    @Test
    fun `event payload carries what the watcher phone actually needs`() {
        val payload = RelayPayloads.event(event, shareMedNames = true, mismatchSummary = "1 missing")
        assertEquals("slot-1@1763294400000", payload["id"])
        assertEquals("slot-1", payload["slotId"])
        assertEquals(DoseStatus.OVERRIDE.name, payload["status"])
        assertEquals("RAN_OUT", payload["reason"])
        assertEquals(47L, payload["lateMinutes"])
    }

    @Test
    fun `med names are stripped from the summary unless she shares them`() {
        val shared = RelayPayloads.event(event, true, "1 missing (Metformin 500)")
        assertEquals("1 missing (Metformin 500)", shared["summary"])

        val withheld = RelayPayloads.event(event, false, "1 missing (Metformin 500)")
        assertEquals("1 missing", withheld["summary"])
    }

    @Test
    fun `lateness is null when the dose has not been logged`() {
        val open = event.copy(loggedAt = null, status = DoseStatus.PENDING.name)
        assertNull(RelayPayloads.lateMinutes(open))
        assertNull(RelayPayloads.event(open, true, null)["lateMinutes"])
    }

    @Test
    fun `lateness never goes negative for an early dose`() {
        val early = event.copy(loggedAt = event.scheduledAt!! - 600_000)
        assertEquals(0L, RelayPayloads.lateMinutes(early))
    }

    @Test
    fun `slot payload carries timing and pill count but no med names by default`() {
        val payload = RelayPayloads.slot(
            slot,
            medNamesById = mapOf("med-a" to "Metformin 500", "med-b" to "Lisinopril 10"),
            shareMedNames = false,
        )
        assertEquals(4, payload["pillCount"])
        assertEquals(9 * 60, payload["minuteOfDay"])
        assertEquals(240, payload["hardDeadlineMinutes"])
        assertNull(payload["meds"])
        RelayPayloads.FORBIDDEN_KEYS.forEach { assertFalse(payload.containsKey(it)) }
    }

    @Test
    fun `slot payload includes med names once she opts in`() {
        val payload = RelayPayloads.slot(
            slot,
            medNamesById = mapOf("med-a" to "Metformin 500", "med-b" to "Lisinopril 10"),
            shareMedNames = true,
        )
        @Suppress("UNCHECKED_CAST")
        val meds = payload["meds"] as List<Map<String, Any?>>
        assertEquals(2, meds.size)
        assertEquals("Metformin 500", meds.first()["name"])
    }

    @Test
    fun `settings payload is exactly the three fields both phones need`() {
        val payload = RelayPayloads.settings(45, shareMedNames = true, escalateSecondAlert = false)
        assertEquals(setOf("alertDelayMinutes", "shareMedNames", "escalateSecondAlert"), payload.keys)
        assertEquals(45, payload["alertDelayMinutes"])
    }

    @Test
    fun `cleared statuses are recognised from the wire`() {
        assertTrue(RelayPayloads.isClearedStatus("VERIFIED"))
        assertTrue(RelayPayloads.isClearedStatus("OVERRIDE"))
        assertTrue(RelayPayloads.isClearedStatus("UNVERIFIED"))
        assertTrue(RelayPayloads.isClearedStatus("HELD"))
        assertFalse(RelayPayloads.isClearedStatus("PENDING"))
        assertFalse(RelayPayloads.isClearedStatus("MISSED"))
        assertFalse(RelayPayloads.isClearedStatus("WAITING_FOR_HOME"))
        assertFalse(RelayPayloads.isClearedStatus("nonsense"))
    }
}
