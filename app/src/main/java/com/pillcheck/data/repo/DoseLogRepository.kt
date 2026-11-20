package com.pillcheck.data.repo

import com.pillcheck.data.local.DoseLogDao
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The doctor log: one row per medicine per dose, kept on their phone indefinitely.
 *
 * Rows are written only when a dose closes, so there is nowhere for a delay, a retake count or a
 * location to end up in something a doctor reads.
 */
class DoseLogRepository(private val dao: DoseLogDao) {

    fun observeDay(date: LocalDate, zone: ZoneId): Flow<List<DoseEvent>> {
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return dao.observeBetween(from, to).map { rows -> rows.map { it.toDomain() } }
    }

    fun observeRecent(limit: Int = 500): Flow<List<DoseEvent>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    suspend fun between(from: Instant, to: Instant): List<DoseEvent> =
        dao.between(from.toEpochMilli(), to.toEpochMilli()).map { it.toDomain() }

    suspend fun event(id: String): DoseEvent? = dao.byId(id)?.toDomain()

    suspend fun closedIds(): Set<String> = dao.allIds().toSet()

    suspend fun isEmpty(): Boolean = dao.count() == 0

    /** The dose immediately before [before], whatever dose time it belonged to. */
    suspend fun mostRecentBefore(before: Instant): DoseEvent? =
        dao.mostRecentBefore(before.toEpochMilli())?.toDomain()

    /** Close a dose: taken, partial or missed is derived from the lines. */
    suspend fun close(
        slot: DoseSlot,
        scheduledAt: Instant,
        lines: List<DoseLine>,
        closedAt: Instant = Instant.now(),
    ): DoseEvent {
        val event = DoseEvent(
            id = DoseEvent.idFor(slot.id, scheduledAt),
            slotId = slot.id,
            scheduledAt = scheduledAt,
            lines = lines,
            closedAt = closedAt,
        )
        dao.saveEvent(event.toEventEntity(), event.toLineEntities())
        return event
    }

    /** Nothing was taken by the missed cutoff. */
    suspend fun closeMissed(
        slot: DoseSlot,
        scheduledAt: Instant,
        prescribed: List<DoseLine>,
        closedAt: Instant = Instant.now(),
    ): DoseEvent = close(
        slot = slot,
        scheduledAt = scheduledAt,
        lines = prescribed.map { it.copy(taken = 0, takenAt = null) },
        closedAt = closedAt,
    )

    /**
     * Credit a carried-over medicine to the missed dose it belonged to, with the time it was
     * actually taken. That is where the doctor expects to see it, and it keeps the later dose's
     * own row honest.
     */
    suspend fun creditCarriedOver(
        missedEventId: String,
        credited: List<DoseLine>,
    ): DoseEvent? {
        val existing = dao.byId(missedEventId)?.toDomain() ?: return null
        val byMed = credited.associateBy { it.medId }
        val merged = existing.lines.map { line ->
            val credit = byMed[line.medId] ?: return@map line
            line.copy(
                taken = (line.taken + credit.taken).coerceAtMost(line.prescribed),
                takenAt = credit.takenAt ?: line.takenAt,
            )
        }
        val updated = existing.copy(lines = merged)
        dao.saveEvent(updated.toEventEntity(), updated.toLineEntities())
        return updated
    }

    /** Per-medicine totals for the PDF summary. */
    fun summarize(events: List<DoseEvent>): Map<String, Summary> {
        val out = HashMap<String, MutableSummary>()
        for (event in events) {
            for (line in event.lines) {
                val summary = out.getOrPut(line.medId) { MutableSummary() }
                summary.prescribedDoses++
                when {
                    line.complete && line.taken > 0 -> summary.takenInFull++
                    line.taken > 0 -> summary.partial++
                    else -> summary.missed++
                }
                line.takenAt?.let { takenAt ->
                    summary.minutesLate +=
                        ((takenAt.toEpochMilli() - event.scheduledAt.toEpochMilli()) / 60_000L)
                            .coerceAtLeast(0L)
                }
            }
        }
        return out.mapValues { (_, value) ->
            Summary(
                prescribedDoses = value.prescribedDoses,
                takenInFull = value.takenInFull,
                partial = value.partial,
                missed = value.missed,
                medianMinutesLate = median(value.minutesLate),
            )
        }
    }

    data class Summary(
        val prescribedDoses: Int,
        val takenInFull: Int,
        val partial: Int,
        val missed: Int,
        val medianMinutesLate: Long?,
    )

    private class MutableSummary {
        var prescribedDoses = 0
        var takenInFull = 0
        var partial = 0
        var missed = 0
        val minutesLate = mutableListOf<Long>()
    }

    private fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2
        }
    }

    companion object {
        fun statusOf(event: DoseEvent): DoseStatus = event.status
    }
}
