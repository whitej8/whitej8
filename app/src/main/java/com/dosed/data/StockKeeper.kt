package com.dosed.data

import com.dosed.DosedApp
import com.dosed.data.db.entities.MedicationEntity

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
     * Counts come down at the dose, on Taken and on Cleared by hand, and never on Missed: that is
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
