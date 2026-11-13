package com.pillcheck.data.remote

import com.pillcheck.data.local.DayMask
import com.pillcheck.data.local.DoseEventEntity
import com.pillcheck.data.local.SlotWithItems
import com.pillcheck.domain.DoseStatus
import kotlinx.coroutines.flow.Flow

/**
 * The relay carries dose events and the schedule, and nothing else. No photo, no per-pill match
 * detail, no embedding, no location, no home Wi-Fi.
 *
 * [RelayPayloads] is the single place that turns local rows into relay documents, so there is
 * exactly one place to audit and one place to test. See `RelayPayloadsTest`.
 */
interface Relay {

    /** False when no google-services.json was bundled; everything else degrades quietly. */
    val isConfigured: Boolean

    /** Firebase anonymous auth. Returns the uid, or null if sign-in failed. */
    suspend fun signIn(): String?

    suspend fun createHousehold(patientUid: String, pairingCode: String): String

    /** Watcher side of pairing. Returns the household id on success. */
    suspend fun joinHousehold(householdId: String, pairingCode: String, watcherUid: String): Boolean

    suspend fun registerDeviceToken(householdId: String, uid: String, token: String)

    suspend fun publishSettings(householdId: String, payload: Map<String, Any?>)

    suspend fun publishSlots(householdId: String, slots: List<Map<String, Any?>>)

    suspend fun publishScheduleChange(householdId: String, id: String, payload: Map<String, Any?>)

    /** Returns the server timestamp the event landed with, if the write round-tripped. */
    suspend fun publishEvent(householdId: String, id: String, payload: Map<String, Any?>): Long?

    suspend fun unpair(householdId: String)

    fun observeHousehold(householdId: String): Flow<Map<String, Any?>?>

    fun observeSlots(householdId: String): Flow<List<Map<String, Any?>>>

    fun observeEvents(householdId: String, sinceMillis: Long): Flow<List<Map<String, Any?>>>

    fun observeScheduleChanges(householdId: String, sinceMillis: Long): Flow<List<Map<String, Any?>>>

    /** One-shot read used by the watcher alarm before it decides a dose is late. */
    suspend fun fetchEventsOnce(householdId: String, sinceMillis: Long): List<Map<String, Any?>>
}

/**
 * Local row -> relay document. Deliberately allow-list shaped: fields are named one by one, so a
 * new local column cannot leak by accident.
 */
object RelayPayloads {

    /** Keys that must never appear in anything handed to [Relay]. Asserted in tests. */
    val FORBIDDEN_KEYS: Set<String> = setOf(
        "photoUri", "photo", "matchDetail", "matchDetailJson", "embedding", "labHistogram",
        "latitude", "longitude", "wifiSsid", "wifiBssid", "imprint", "referencePhotoUris",
    )

    fun settings(
        alertDelayMinutes: Int,
        shareMedNames: Boolean,
        escalateSecondAlert: Boolean,
    ): Map<String, Any?> = mapOf(
        "alertDelayMinutes" to alertDelayMinutes,
        "shareMedNames" to shareMedNames,
        "escalateSecondAlert" to escalateSecondAlert,
    )

    /**
     * The watcher phone needs enough to run its own timers: when the slot fires, which days,
     * how many pills, and the delay/deadline. Med names ride along only if she shares them.
     */
    fun slot(
        slot: SlotWithItems,
        medNamesById: Map<String, String>,
        shareMedNames: Boolean,
    ): Map<String, Any?> = mapOf(
        "id" to slot.slot.id,
        "label" to slot.slot.label,
        "minuteOfDay" to slot.slot.minuteOfDay,
        "daysOfWeekMask" to slot.slot.daysOfWeekMask,
        "pillCount" to slot.items.sumOf { it.qty },
        "alertDelayOverrideMinutes" to slot.slot.alertDelayOverrideMinutes,
        "hardDeadlineMinutes" to slot.slot.hardDeadlineMinutes,
        "earlyWindowMinutes" to slot.slot.earlyWindowMinutes,
        "active" to slot.slot.active,
        "meds" to if (!shareMedNames) null else slot.items.map { item ->
            mapOf(
                "name" to (medNamesById[item.medId] ?: "Med"),
                "qty" to item.qty,
            )
        },
    )

    /**
     * Dose event minus the photo and minus the per-pill detail. The watcher sees that a dose
     * was an Override and why; it does not see which pill was wrong unless she shares names,
     * and never sees the photo.
     */
    fun event(
        event: DoseEventEntity,
        shareMedNames: Boolean,
        mismatchSummary: String?,
    ): Map<String, Any?> = mapOf(
        "id" to event.id,
        "slotId" to event.slotId,
        "scheduledAt" to event.scheduledAt,
        "loggedAt" to event.loggedAt,
        "status" to event.status,
        "reason" to event.reason,
        "reasonNote" to event.reasonNote,
        "hardDeadlineAt" to event.hardDeadlineAt,
        "homeArrivalAt" to event.homeArrivalAt,
        "deviceTime" to event.deviceTime,
        "lateMinutes" to lateMinutes(event),
        // A count-level summary ("1 missing") is the most the watcher gets, and only when she
        // has opted into sharing med names does it ever name a med.
        "summary" to if (shareMedNames) mismatchSummary else mismatchSummary?.let(::stripNames),
    )

    fun scheduleChange(description: String, changedAt: Long): Map<String, Any?> = mapOf(
        "description" to description,
        "changedAt" to changedAt,
    )

    fun lateMinutes(event: DoseEventEntity): Long? {
        val scheduled = event.scheduledAt ?: return null
        val logged = event.loggedAt ?: return null
        return ((logged - scheduled) / 60_000L).coerceAtLeast(0L)
    }

    /** "1 missing (Metformin)" -> "1 missing". Keeps counts, drops med names. */
    private fun stripNames(summary: String): String =
        summary.replace(Regex("\\s*\\([^)]*\\)"), "").trim()

    fun isClearedStatus(status: String): Boolean =
        runCatching { DoseStatus.valueOf(status).isCleared }.getOrDefault(false)

    fun daysMaskOrAll(mask: Int?): Int = mask ?: DayMask.ALL
}
