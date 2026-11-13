package com.pillcheck.data.repo

import com.pillcheck.data.local.ScheduleChangeEntity
import com.pillcheck.data.local.ScheduleDao
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.remote.Relay
import com.pillcheck.data.remote.RelayPayloads
import com.pillcheck.domain.DoseSlot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * She owns the schedule. Every change is mirrored to the relay so the watcher phone can run its
 * own late timers, and every change is also written to the log as a line he can read -- a moved
 * dose must not look like a missed one.
 */
class ScheduleRepository(
    private val dao: ScheduleDao,
    private val medications: MedicationRepository,
    private val relay: Relay,
    private val settings: SettingsStore,
) {

    fun observeSlots(): Flow<List<DoseSlot>> =
        dao.observeActiveSlots().map { rows -> rows.map { it.toDomain() } }

    suspend fun slots(): List<DoseSlot> = dao.activeSlots().map { it.toDomain() }

    suspend fun slot(id: String): DoseSlot? = dao.slot(id)?.toDomain()

    suspend fun save(slot: DoseSlot, changeDescription: String? = null) {
        dao.saveSlot(slot.toEntity(), slot.itemEntities())
        changeDescription?.let { recordChange(it) }
        publishSchedule()
    }

    suspend fun deactivate(slotId: String, label: String) {
        dao.deactivate(slotId)
        recordChange("$label dose removed")
        publishSchedule()
    }

    fun observeChanges(): Flow<List<ScheduleChangeEntity>> = dao.observeChanges()

    suspend fun recordChange(description: String) {
        val change = ScheduleChangeEntity(
            id = UUID.randomUUID().toString(),
            description = description,
            changedAt = System.currentTimeMillis(),
            synced = false,
        )
        dao.upsertChange(change)
        pushChanges()
    }

    /** Push the whole schedule and the alert delay. Safe to call repeatedly. */
    suspend fun publishSchedule() {
        val householdId = settings.currentHouseholdId() ?: return
        if (!relay.isConfigured) return
        val current = settings.currentSettings()
        val names = medications.namesById()
        val payload = dao.activeSlots().map {
            RelayPayloads.slot(it, names, current.shareMedNames)
        }
        relay.publishSlots(householdId, payload)
        relay.publishSettings(
            householdId,
            RelayPayloads.settings(
                alertDelayMinutes = current.alertDelayMinutes,
                shareMedNames = current.shareMedNames,
                escalateSecondAlert = current.escalateSecondAlert,
            ),
        )
        pushChanges()
    }

    private suspend fun pushChanges() {
        val householdId = settings.currentHouseholdId() ?: return
        if (!relay.isConfigured) return
        dao.unsyncedChanges().forEach { change ->
            runCatching {
                relay.publishScheduleChange(
                    householdId,
                    change.id,
                    RelayPayloads.scheduleChange(change.description, change.changedAt),
                )
                dao.markChangeSynced(change.id)
            }
        }
    }

    /** Watcher side: replace the mirrored schedule with what the relay says. */
    suspend fun applyMirroredSlots(slots: List<DoseSlot>) {
        slots.forEach { dao.saveSlot(it.toEntity(), it.itemEntities()) }
        dao.deleteSlotsNotIn(slots.map { it.id }.ifEmpty { listOf("__none__") })
    }

    suspend fun applyMirroredChange(id: String, description: String, changedAt: Long) {
        dao.upsertChange(
            ScheduleChangeEntity(
                id = id,
                description = description,
                changedAt = changedAt,
                synced = true,
            ),
        )
    }
}
