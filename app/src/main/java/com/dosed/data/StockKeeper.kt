package com.dosed.data

import com.dosed.DosedApp
import com.dosed.data.db.entities.MedicationEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** One medicine's stock, as the pill box and the medicine screen show it. */
data class StockLine(
    val medicineId: Long,
    val name: String,
    val totalOnHand: Int?,
    val inBox: Int,
    val inBottle: Int?,
    val reorderAt: Int,
    val needsReorder: Boolean,
)

/**
 * How many are left, and when to say so.
 *
 * Two numbers per medicine, because a bottle and a pill box are different places. **Filling the
 * box moves pills; it does not consume them**, and that is exactly what makes a reorder visible
 * at the right moment: the bottle is low while a full box still stands between you and running
 * out (SPEC.md section 12).
 */
class StockKeeper(private val app: DosedApp) {

    /**
     * Counts come down at the dose, on Taken and on a manual review, and never on Missed: that is
     * when a pill is actually consumed.
     */
    suspend fun consumeForDose(eventId: Long) {
        val lines = app.database.doseLog().lines(eventId)
        for (line in lines) {
            val medicine = app.database.medicines().byId(line.medicationId) ?: continue
            val units = (line.expectedCount * medicine.form.unitsPerDose).toInt().coerceAtLeast(0)
            if (units == 0) continue
            val total = medicine.totalOnHand ?: continue

            val updated = medicine.copy(
                totalOnHand = (total - units).coerceAtLeast(0),
                // Taken out of the box, so the box goes down with the total and the bottle is
                // unchanged. Taken straight from the bottle, the box is already zero.
                inOrganizer = (medicine.inOrganizer - units).coerceAtLeast(0),
            )
            app.database.medicines().update(updated)
            tellIfLow(updated)
        }
    }

    /** Filling the box: the total is unchanged, the box goes up, and bottle stock falls. */
    suspend fun fillBox(medicineId: Long, units: Int) {
        val medicine = app.database.medicines().byId(medicineId) ?: return
        val updated = medicine.copy(inOrganizer = (medicine.inOrganizer + units).coerceAtLeast(0))
        app.database.medicines().update(updated)
        tellIfLow(updated)
    }

    /**
     * Refill now: the box is set back to a full week of whatever is scheduled.
     *
     * A week is counted from the schedule rather than guessed at, days of the week included, and
     * nothing is consumed by doing it. The total on hand is untouched, so a bottle that is low
     * stays low and keeps saying so.
     */
    suspend fun refillWeek() {
        val items = app.database.schedule().allItemsNow()
        val slots = app.database.schedule().slotList().associateBy { it.id }
        val perMedicine = mutableMapOf<Long, Int>()
        for (item in items) {
            val slot = slots[item.slotId] ?: continue
            val daysAWeek = (0..6).count { slot.daysOfWeek shr it and 1 == 1 }
            perMedicine[item.medicationId] =
                (perMedicine[item.medicationId] ?: 0) + item.count * daysAWeek
        }
        for ((medicineId, weekly) in perMedicine) {
            val medicine = app.database.medicines().byId(medicineId) ?: continue
            val units = (weekly * medicine.form.unitsPerDose).toInt().coerceAtLeast(0)
            val updated = medicine.copy(inOrganizer = units)
            app.database.medicines().update(updated)
            tellIfLow(updated)
        }
    }

    /** Every medicine's two numbers, and whether the bottle is low. */
    fun lines(): Flow<List<StockLine>> =
        combine(app.database.medicines().active(), app.settings.settings) { medicines, settings ->
            medicines.map { medicine ->
                val threshold = medicine.reorderAtOverride ?: settings.reorderAtUnits
                StockLine(
                    medicineId = medicine.id,
                    name = medicine.name,
                    totalOnHand = medicine.totalOnHand,
                    inBox = medicine.inOrganizer,
                    inBottle = bottleStock(medicine),
                    reorderAt = threshold,
                    needsReorder = needsReordering(medicine, threshold),
                )
            }
        }

    suspend fun setTotal(medicineId: Long, total: Int?) {
        val medicine = app.database.medicines().byId(medicineId) ?: return
        app.database.medicines().update(medicine.copy(totalOnHand = total))
    }

    private suspend fun tellIfLow(medicine: MedicationEntity) {
        val threshold = medicine.reorderAtOverride ?: app.settings.current().reorderAtUnits
        val bottle = bottleStock(medicine) ?: return
        if (bottle > threshold) return
        // A skipped count never warns: zero on hand is not the same as out of stock, which is why
        // the count question reads "Skip for now" rather than defaulting to nothing.
        app.caregiver.needsReordering(medicine.name, bottle)
    }

    companion object {
        /** What a reorder is judged against: everything on hand, less whatever is in the box. */
        fun bottleStock(medicine: MedicationEntity): Int? =
            medicine.totalOnHand?.let { (it - medicine.inOrganizer).coerceAtLeast(0) }

        fun needsReordering(medicine: MedicationEntity, threshold: Int): Boolean =
            bottleStock(medicine)?.let { it <= threshold } ?: false
    }
}
