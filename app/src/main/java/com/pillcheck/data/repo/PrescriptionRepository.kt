package com.pillcheck.data.repo

import com.pillcheck.data.local.OrganizerDao
import com.pillcheck.data.local.ScheduleDao
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.MedicineType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The prescription: dose times and the medicines in each. They own it; changes take effect from
 * the next dose time.
 */
class PrescriptionRepository(
    private val dao: ScheduleDao,
    private val organizerDao: OrganizerDao,
) {

    fun observeSlots(): Flow<List<DoseSlot>> =
        dao.observeActiveSlots().map { rows -> rows.map { it.toDomain() } }

    suspend fun slots(): List<DoseSlot> = dao.activeSlots().map { it.toDomain() }

    suspend fun slot(id: String): DoseSlot? = dao.slot(id)?.toDomain()

    /**
     * Saving a dose time marks any organizer compartment that holds it for re-checking, because
     * a compartment filled before the change no longer matches what the dose expects.
     */
    suspend fun save(slot: DoseSlot) {
        dao.saveSlot(slot.toEntity(), slot.itemEntities())
        organizerDao.markSlotForRecheck(slot.id, needsRecheck = true)
    }

    suspend fun deactivate(slotId: String) {
        dao.deactivate(slotId)
        organizerDao.markSlotForRecheck(slotId, needsRecheck = true)
    }

    /**
     * Units of each medicine consumed per day across the whole prescription, which is what turns
     * a pill count into days of supply for the pharmacy reminder.
     */
    suspend fun dailyUnitsByMed(typeOf: (String) -> MedicineType): Map<String, Double> {
        val perWeek = HashMap<String, Double>()
        for (slot in slots()) {
            val daysPerWeek = slot.daysOfWeek.size
            for (item in slot.items) {
                val units = item.count * typeOf(item.medId).unitsPerDose * daysPerWeek
                perWeek[item.medId] = (perWeek[item.medId] ?: 0.0) + units
            }
        }
        return perWeek.mapValues { it.value / 7.0 }
    }
}
