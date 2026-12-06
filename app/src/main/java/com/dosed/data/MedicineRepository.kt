package com.dosed.data

import com.dosed.data.db.DosedDatabase
import com.dosed.data.db.entities.DoseSlotEntity
import com.dosed.data.db.entities.DoseSlotItemEntity
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.domain.CourseFinished
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.ImportPlan
import com.dosed.domain.MedicationForm
import com.dosed.domain.PrescriptionParser
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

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
     * context are not something anyone can usefully judge; corrections happen on the dose times
     * screen it opens on (SPEC.md section 7).
     *
     * **A medicine already here is left alone.** With no review step in front of this, importing
     * the same export twice would otherwise put every medicine in twice, and two of one medicine
     * in one dose is a dosing error that nothing on screen would call one. Matching is by name
     * and strength, ignoring case, because that is what the person reads them by.
     */
    suspend fun saveImported(planned: List<ImportPlan.PlannedMedicine>) {
        val already = database.medicines().activeList()
            .map { "${it.name.trim()} ${it.strength.trim()}".lowercase() }
            .toMutableSet()
        for (medicine in planned) {
            val key = "${medicine.parsed.name.trim()} ${medicine.parsed.strength.trim()}"
                .lowercase()
            if (!already.add(key)) continue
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

    /**
     * A dose has been taken: start any course it begins, and say which courses it ended.
     *
     * Day one of a course is the day its first dose is actually taken. The written date will not
     * do: an export's prescription date can be a year old, and counting from it would finish a
     * course that was never begun.
     *
     * The end is announced at the **last** dose of the final day and only there. A medicine
     * taken morning and night finishes at night, and saying so in the morning would be telling
     * someone they had finished when a dose was still to come.
     *
     * @return one entry per course this dose completed, in the order the medicines are named
     */
    suspend fun doseTaken(
        medicineIds: List<Long>,
        on: LocalDate,
        slotMinuteOfDay: Int,
    ): List<CourseFinished> {
        val finished = mutableListOf<CourseFinished>()
        for (id in medicineIds.distinct()) {
            val entity = database.medicines().byId(id) ?: continue
            val days = entity.courseDays?.takeIf { it > 0 } ?: continue

            val startedOn = entity.courseStartedEpochDay?.let(LocalDate::ofEpochDay)
                ?: on.also {
                    database.medicines().update(
                        entity.copy(courseStartedEpochDay = it.toEpochDay()),
                    )
                }

            val lastDay = startedOn.plusDays((days - 1).toLong())
            if (lastDay != on) continue
            if (!isLastDoseOfDay(id, slotMinuteOfDay)) continue
            finished += CourseFinished(entity.name, days)
        }
        return finished
    }

    /** Whether [slotMinuteOfDay] is the latest dose time this medicine is in. */
    private suspend fun isLastDoseOfDay(medicineId: Long, slotMinuteOfDay: Int): Boolean {
        val slots = database.schedule().slotList().associateBy { it.id }
        val minutes = database.schedule().allItemsNow()
            .filter { it.medicationId == medicineId }
            .mapNotNull { slots[it.slotId]?.minuteOfDay }
        // In no dose time at all: this dose is the only one there is to say it on.
        val latest = minutes.maxOrNull() ?: return true
        return slotMinuteOfDay >= latest
    }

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
    // Only a stated expiry may ever stop a reminder (SPEC.md section 8), which is exactly what
    // endsOn() is and is not.
    validUntilEpochDay = endsOn()?.toEpochDay(),
    // The directions stating a course is the only thing that ends a medicine short of an
    // expiry, and it starts counting at its first dose rather than here.
    courseDays = courseDays,
    // Kept to be said in advance, and never to stop anything.
    refillsByEpochDay = refillsUntil?.toEpochDay(),
    sourceLine = sourceLine,
    // A skipped count must never trigger a refill alarm, because 0 is not out of stock.
    totalOnHand = quantity,
)
