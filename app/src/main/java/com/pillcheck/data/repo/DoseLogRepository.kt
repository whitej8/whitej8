package com.pillcheck.data.repo

import android.net.Uri
import android.util.Log
import com.pillcheck.data.local.DoseEventDao
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.remote.Relay
import com.pillcheck.data.remote.RelayPayloads
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.OverrideReason
import com.pillcheck.domain.PillMatchDetail
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class DoseLogRepository(
    private val dao: DoseEventDao,
    private val relay: Relay,
    private val settings: SettingsStore,
    private val medications: MedicationRepository,
) {

    fun observeDay(date: LocalDate, zone: ZoneId): Flow<List<DoseEvent>> {
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return dao.observeBetween(from, to).map { rows -> rows.map { it.toDomain() } }
    }

    fun observeHistory(days: Long, zone: ZoneId): Flow<List<DoseEvent>> {
        val from = LocalDate.now(zone).minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
        return dao.observeHistorySince(from).map { rows -> rows.map { it.toDomain() } }
    }

    suspend fun event(id: String): DoseEvent? = dao.byId(id)?.toDomain()

    suspend fun clearedIds(): Set<String> =
        dao.clearedIds(DoseStatus.entries.filter { it.isCleared }.map { it.name }).toSet()

    suspend fun openEvents(): List<DoseEvent> =
        dao.withStatus(listOf(DoseStatus.PENDING.name, DoseStatus.WAITING_FOR_HOME.name))
            .map { it.toDomain() }

    /**
     * Idempotent: the T alarm, an early clear and a watcher mirror all converge on the same row.
     */
    suspend fun ensurePending(
        slot: DoseSlot,
        scheduledAt: Instant,
        alertDelay: Duration,
        now: Instant = Instant.now(),
    ): DoseEvent {
        val id = DoseEvent.idFor(slot.id, scheduledAt)
        dao.byId(id)?.let { return it.toDomain() }
        val event = DoseEvent(
            id = id,
            slotId = slot.id,
            scheduledAt = scheduledAt,
            status = DoseStatus.PENDING,
            nextAlarmAt = DoseTimeline.nextRepeatAfter(scheduledAt, alertDelay, now),
            hardDeadlineAt = DoseTimeline.hardDeadlineAt(slot, scheduledAt),
            deviceTime = now,
        )
        dao.upsert(event.toEntity())
        return event
    }

    suspend fun update(event: DoseEvent) = dao.upsert(event.toEntity())

    /**
     * A photo cleared the dose. [status] is VERIFIED, OVERRIDE, UNVERIFIED or HELD; only the
     * first is a clean match.
     */
    suspend fun logCleared(
        eventId: String,
        status: DoseStatus,
        photoUri: String?,
        matchDetail: List<PillMatchDetail>,
        reason: OverrideReason? = null,
        reasonNote: String? = null,
        now: Instant = Instant.now(),
    ): DoseEvent? {
        val existing = dao.byId(eventId)?.toDomain() ?: return null
        val cleared = existing.copy(
            status = status,
            loggedAt = now,
            deviceTime = now,
            nextAlarmAt = null,
            photoUri = photoUri,
            matchDetail = matchDetail,
            reason = reason,
            reasonNote = reasonNote,
            synced = false,
        )
        dao.upsert(cleared.toEntity())
        syncPending()
        return cleared
    }

    /** As-needed meds: log-only, no slot, no alert. */
    suspend fun logAsNeeded(
        medIds: List<String>,
        photoUri: String?,
        now: Instant = Instant.now(),
    ): DoseEvent {
        val event = DoseEvent(
            id = "asneeded-${UUID.randomUUID()}",
            slotId = null,
            scheduledAt = null,
            status = DoseStatus.AS_NEEDED,
            loggedAt = now,
            deviceTime = now,
            photoUri = photoUri,
            matchDetail = medIds.map {
                PillMatchDetail(it, null, 0, 0, PillMatchDetail.Verdict.COUNT_ONLY)
            },
        )
        dao.upsert(event.toEntity())
        syncPending()
        return event
    }

    suspend fun markDelayed(eventId: String, nextAlarmAt: Instant) {
        val existing = dao.byId(eventId)?.toDomain() ?: return
        dao.upsert(existing.copy(nextAlarmAt = nextAlarmAt).toEntity())
    }

    suspend fun markWaitingForHome(eventId: String, hardDeadlineAt: Instant) {
        val existing = dao.byId(eventId)?.toDomain() ?: return
        dao.upsert(
            existing.copy(
                status = DoseStatus.WAITING_FOR_HOME,
                hardDeadlineAt = hardDeadlineAt,
                nextAlarmAt = hardDeadlineAt,
                synced = false,
            ).toEntity(),
        )
        syncPending()
    }

    suspend fun markHomeArrival(eventId: String, arrivedAt: Instant, nextAlarmAt: Instant) {
        val existing = dao.byId(eventId)?.toDomain() ?: return
        dao.upsert(
            existing.copy(
                status = DoseStatus.PENDING,
                homeArrivalAt = arrivedAt,
                nextAlarmAt = nextAlarmAt,
                synced = false,
            ).toEntity(),
        )
        syncPending()
    }

    suspend fun markMissed(eventId: String, now: Instant = Instant.now()) {
        val existing = dao.byId(eventId)?.toDomain() ?: return
        if (existing.status.isCleared) return
        dao.upsert(
            existing.copy(
                status = DoseStatus.MISSED,
                nextAlarmAt = null,
                loggedAt = existing.loggedAt ?: now,
                synced = false,
            ).toEntity(),
        )
        syncPending()
    }

    suspend fun bumpRetake(eventId: String): Int {
        val existing = dao.byId(eventId)?.toDomain() ?: return 0
        val next = existing.retakeCount + 1
        dao.upsert(existing.copy(retakeCount = next).toEntity())
        return next
    }

    /** Events queue in Room when offline and go out on the next successful write. */
    suspend fun syncPending() {
        val householdId = settings.currentHouseholdId() ?: return
        if (!relay.isConfigured) return
        val shareNames = settings.currentSettings().shareMedNames
        val names = medications.namesById()
        dao.unsynced().forEach { row ->
            val detail = row.toDomain().matchDetail.map { d ->
                d.copy(medName = d.medName ?: d.medId?.let(names::get))
            }
            val summary = summarizeMismatch(detail)
            val serverTime = relay.publishEvent(
                householdId,
                row.id,
                RelayPayloads.event(row, shareNames, summary),
            )
            if (serverTime != null) dao.markSynced(row.id, serverTime)
        }
    }

    /** Watcher side: mirror of a relayed event. Never carries a photo or per-pill detail. */
    suspend fun applyMirroredEvent(event: DoseEvent) {
        val existing = dao.byId(event.id)?.toDomain()
        dao.upsert(
            event.copy(
                // Keep whatever the local row already knew; the mirror is authoritative for
                // status and times only.
                retakeCount = existing?.retakeCount ?: 0,
                photoUri = null,
                synced = true,
            ).toEntity(),
        )
    }

    /** Photos auto-delete after the retention window (default 30 days, adjustable). */
    suspend fun purgeOldPhotos(now: Instant = Instant.now()) {
        val days = settings.currentSettings().photoRetentionDays
        val cutoff = now.minus(Duration.ofDays(days.toLong())).toEpochMilli()
        dao.photosOlderThan(cutoff).forEach { row ->
            row.photoUri?.let { uri ->
                runCatching { Uri.parse(uri).path?.let { File(it).delete() } }
                    .onFailure { Log.w(TAG, "photo delete failed", it) }
            }
            dao.clearPhoto(row.id)
        }
    }

    private companion object {
        const val TAG = "DoseLogRepository"
    }
}
