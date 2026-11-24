package com.dosed.data

import com.dosed.data.db.DosedDatabase
import com.dosed.data.db.entities.DoseSlotEntity
import com.dosed.data.db.entities.DoseSlotItemEntity
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.ImportPlan
import com.dosed.domain.MedicationForm
import com.dosed.domain.PrescriptionParser
import kotlinx.coroutines.flow.Flow

/**
 * Medicines, and the dose times they are in.
 *
 * The decisions live in `ImportPlan` and `PrescriptionParser`, which are pure Kotlin and tested.
 * This writes what they decided.
 */
class MedicineRepository(private val database: DosedDatabase) {

    fun medicines(): Flow<List<MedicationEntity>> = database.medicines().active()

    fun slots(): Flow<List<DoseSlotEntity>> = database.schedule().slots()

    /**
     * Writes an import. Everything found is imported, because a name and a strength out of
     * context are not something anyone can usefully judge; corrections happen on the review
     * screen before this is called (SPEC.md section 7).
     */
    suspend fun saveImported(planned: List<ImportPlan.PlannedMedicine>) {
        for (medicine in planned) {
            val id = database.medicines().insert(medicine.parsed.toEntity())
            for (dose in medicine.doses) {
                val slotId = slotAt(dose.minuteOfDay)
                database.schedule().putItem(
                    DoseSlotItemEntity(slotId = slotId, medicationId = id, count = dose.count),
                )
            }
        }
    }

    /**
     * One typed in by hand: a medicine, a supplement, or anything else taken in the same handful.
     * Leaving supplements out would make the pill count wrong at every dose (SPEC.md section 7).
     */
    suspend fun add(name: String, strength: String): Long = database.medicines().insert(
        MedicationEntity(
            name = name.trim(),
            strength = strength.trim(),
            form = MedicationForm.UNKNOWN,
            // Unknown form lands in needs-an-image, because asking for the photo is the safer
            // error and it is one drag to change.
            requiresImage = MedicationForm.UNKNOWN.defaultRequiresImage,
            sourceLine = "Added by hand",
        ),
    )

    /** The dose time at that minute, made if it is not there yet. */
    suspend fun slotAt(minuteOfDay: Int): Long {
        database.schedule().slotList().firstOrNull { it.minuteOfDay == minuteOfDay }
            ?.let { return it.id }
        return database.schedule().insertSlot(
            DoseSlotEntity(name = DoseTimeFormat.label(minuteOfDay), minuteOfDay = minuteOfDay),
        )
    }
}

/**
 * The prescription detail is kept verbatim, including the line it was read from, because the
 * import is a copy of the prescription and there is nothing more authoritative to check a row
 * against (SPEC.md section 7).
 */
private fun PrescriptionParser.ParsedMedicine.toEntity() = MedicationEntity(
    name = name,
    strength = strength,
    form = form,
    // The dosage form is a hint for the default and nothing more: which medicines are checked is
    // the user's decision, per medicine (SPEC.md section 5).
    requiresImage = form.defaultRequiresImage,
    prescriber = prescriber,
    directions = instructions,
    writtenDateEpochDay = prescribedOn?.toEpochDay(),
    daySupply = daySupply,
    refills = refills,
    // Only a stated expiry or refills-lapse date may ever stop a reminder (SPEC.md section 8),
    // which is exactly what endsOn() is and is not.
    validUntilEpochDay = endsOn()?.toEpochDay(),
    sourceLine = sourceLine,
    // A skipped count must never trigger a refill alarm, because 0 is not out of stock.
    totalOnHand = quantity,
)
