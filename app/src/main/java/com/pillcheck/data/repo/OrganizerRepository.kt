package com.pillcheck.data.repo

import com.pillcheck.data.local.OrganizerDao
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Organizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate

/**
 * The pill organizer: the layout they fill, when to remind them, and which fills have been
 * verified. Fills are not part of the doctor log -- they are about the box, not about a dose.
 */
class OrganizerRepository(private val dao: OrganizerDao) {

    fun observe(): Flow<Organizer?> =
        dao.observe().combine(dao.observeCompartments()) { organizer, compartments ->
            organizer?.toDomain(compartments)
        }

    suspend fun current(): Organizer? {
        val row = dao.current() ?: return null
        return row.toDomain(dao.compartments())
    }

    suspend fun save(organizer: Organizer) {
        val existing = dao.current()
        dao.upsert(organizer.toEntity(remindedOn = existing?.remindedOn))
        dao.clearCompartments()
        val compartments = organizer.compartmentEntities()
        if (compartments.isNotEmpty()) dao.upsertCompartments(compartments)
    }

    suspend fun compartmentsNeedingRecheck(): List<Organizer.Compartment> =
        dao.compartments().filter { it.needsRecheck }
            .map { Organizer.Compartment(it.dayIndex, it.slotId) }

    /**
     * Refill day defaults to the day after the last verified day, so a 7-day box refills on the
     * same weekday each week. A partial fill moves it earlier by itself.
     */
    suspend fun recordVerifiedFill(
        verifiedThrough: LocalDate,
        at: Instant = Instant.now(),
    ): Organizer? {
        val current = current() ?: return null
        val updated = current.copy(
            verifiedThrough = verifiedThrough,
            lastVerifiedAt = at,
            refillDate = verifiedThrough.plusDays(1),
        )
        save(updated)
        dao.clearRechecks()
        return updated
    }

    /** True when today is refill day, or past it, and the box has not been verified since. */
    suspend fun fillDue(today: LocalDate): Boolean {
        val organizer = current() ?: return false
        if (!organizer.enabled) return false
        val refillDate = organizer.refillDate ?: return true
        if (today.isBefore(refillDate)) return false
        val verifiedThrough = organizer.verifiedThrough ?: return true
        return !verifiedThrough.isAfter(today)
    }

    /** The early notice window, 0 to 7 days ahead. Default 0: no early notification. */
    suspend fun earlyNoticeDue(today: LocalDate): Boolean {
        val organizer = current() ?: return false
        if (!organizer.enabled || organizer.earlyNoticeDays <= 0) return false
        val refillDate = organizer.refillDate ?: return false
        val noticeFrom = refillDate.minusDays(organizer.earlyNoticeDays.toLong())
        return !today.isBefore(noticeFrom) && today.isBefore(refillDate)
    }

    suspend fun remindedOn(): LocalDate? =
        dao.current()?.remindedOn?.let(LocalDate::ofEpochDay)

    suspend fun markReminded(today: LocalDate) {
        val row = dao.current() ?: return
        dao.upsert(row.copy(remindedOn = today.toEpochDay()))
    }

    /**
     * Which dose a compartment holds. [dayIndex] is the day across the box, [slotIndex] the
     * position within that day in dose order.
     */
    suspend fun slotIdAt(dayIndex: Int, slotIndex: Int): String? =
        dao.compartments()
            .filter { it.dayIndex == dayIndex }
            .sortedBy { it.orderIndex }
            .getOrNull(slotIndex)
            ?.slotId

    /** A default layout: one compartment per dose time per day, in time order. */
    fun defaultLayout(days: Int, slots: List<DoseSlot>): Organizer = Organizer(
        days = days,
        compartments = (0 until days).flatMap { day ->
            slots.sortedBy { it.timeOfDay }.map { Organizer.Compartment(day, it.id) }
        },
        enabled = true,
    )
}
