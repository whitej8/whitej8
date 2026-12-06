package com.dosed.data

import com.dosed.data.db.DosedDatabase
import com.dosed.data.db.entities.DoseSlotEntity
import com.dosed.data.db.entities.DoseSlotItemEntity
import com.dosed.domain.DoseTimeFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** One medicine inside a dose time, as the schedule screen draws it. */
data class ScheduledItem(
    val itemId: Long,
    val medicineId: Long,
    val name: String,
    val strength: String,
    val count: Int,
    val requiresImage: Boolean,
)

/**
 * A dose time and its contents, in the two groups. Only the first group forms the expectation the
 * check runs against (SPEC.md section 5).
 */
data class ScheduledSlot(
    val id: Long,
    val minuteOfDay: Int,
    val label: String,
    val needsImage: List<ScheduledItem>,
    val noImage: List<ScheduledItem>,
) {
    /**
     * Everything in the dose time, in one list. The split into the two groups is still what the
     * check runs against, but it is not something the user sorts by hand: it follows from whether
     * a medicine has reference photos, which the walkthrough asks for where it makes sense
     * (SPEC.md sections 5 and 9).
     */
    val items: List<ScheduledItem> get() = (needsImage + noImage).sortedBy { it.name }

    val isEmpty: Boolean get() = needsImage.isEmpty() && noImage.isEmpty()
}

/** A medicine in no dose time at all, which is what as-needed looks like. */
data class UnscheduledMedicine(
    val medicineId: Long,
    val name: String,
    val strength: String,
    val requiresImage: Boolean,
)

data class ScheduleView(
    val slots: List<ScheduledSlot>,
    val unscheduled: List<UnscheduledMedicine>,
)

/**
 * The schedule: which medicines are in which dose time, and which group they are in.
 *
 * Moving a medicine between dose times and moving it between the two groups are the same gesture
 * on the screen and two different writes here: the first changes which dose time holds it, the
 * second changes the medicine itself, because a physical form does not change by time of day
 * (SPEC.md section 8).
 */
class ScheduleRepository(private val database: DosedDatabase) {

    fun schedule(): Flow<ScheduleView> = combine(
        database.schedule().slots(),
        database.schedule().allItems(),
        database.medicines().active(),
    ) { slots, items, medicines ->
        val byId = medicines.associateBy { it.id }
        val scheduled = items.mapNotNull { item ->
            val medicine = byId[item.medicationId] ?: return@mapNotNull null
            item.slotId to ScheduledItem(
                itemId = item.id,
                medicineId = medicine.id,
                name = medicine.name,
                strength = medicine.strength,
                count = item.count,
                requiresImage = medicine.requiresImage,
            )
        }.groupBy({ it.first }, { it.second })

        ScheduleView(
            slots = slots.map { slot ->
                val contents = scheduled[slot.id].orEmpty()
                ScheduledSlot(
                    id = slot.id,
                    minuteOfDay = slot.minuteOfDay,
                    label = DoseTimeFormat.label(slot.minuteOfDay),
                    // In the order they were added, oldest first, because `allItems`
                    // comes back in row order. They were sorted by name, so anything new
                    // landed alphabetically, which usually meant at the top, above medicines
                    // that had been there for weeks (user, 2026-12-04).
                    needsImage = contents.filter { it.requiresImage },
                    noImage = contents.filterNot { it.requiresImage },
                )
            },
            unscheduled = medicines
                .filterNot { medicine -> items.any { it.medicationId == medicine.id } }
                .map {
                    UnscheduledMedicine(it.id, it.name, it.strength, it.requiresImage)
                },
        )
    }

    /** Drag between dose times. */
    suspend fun moveToSlot(itemId: Long, toSlotId: Long) {
        val item = database.schedule().itemById(itemId) ?: return
        if (item.slotId == toSlotId) return
        val alreadyThere = database.schedule().itemList(toSlotId)
            .firstOrNull { it.medicationId == item.medicationId }
        if (alreadyThere == null) {
            database.schedule().moveItem(itemId, toSlotId)
        } else {
            // It is in that dose time already, and one dose time holds a medicine once. So it
            // leaves the one it was dragged out of and keeps the count it already had there,
            // rather than the move failing on the unique index and the drag doing nothing.
            database.schedule().deleteItem(item)
        }
    }

    /**
     * Drag between the two groups. Per medicine, not per dose time: a physical form does not
     * change by time of day, so a medicine moved once stays moved everywhere.
     */
    suspend fun setRequiresImage(medicineId: Long, requiresImage: Boolean) {
        database.medicines().setRequiresImage(medicineId, requiresImage)
    }

    /** Drag out of every dose time: unscheduled, and not reminded about. */
    suspend fun unschedule(itemId: Long) {
        database.schedule().itemById(itemId)?.let { database.schedule().deleteItem(it) }
    }

    suspend fun schedule(medicineId: Long, slotId: Long, count: Int = 1) {
        database.schedule().putItem(
            DoseSlotItemEntity(slotId = slotId, medicationId = medicineId, count = count),
        )
    }

    suspend fun setCount(itemId: Long, count: Int) {
        if (count <= 0) return
        database.schedule().setCount(itemId, count)
    }

    /** Both the time and the name, so the two can never say different things. */
    suspend fun setSlotTime(slotId: Long, minuteOfDay: Int) {
        val slot = database.schedule().slot(slotId) ?: return
        database.schedule().updateSlot(
            slot.copy(minuteOfDay = minuteOfDay, name = DoseTimeFormat.label(minuteOfDay)),
        )
    }

    suspend fun addSlot(minuteOfDay: Int): Long = database.schedule().insertSlot(
        DoseSlotEntity(name = DoseTimeFormat.label(minuteOfDay), minuteOfDay = minuteOfDay),
    )

    /** Removing a dose time leaves its medicines unscheduled rather than deleting them. */
    suspend fun removeSlot(slotId: Long) {
        database.schedule().itemList(slotId).forEach { database.schedule().deleteItem(it) }
        database.schedule().slot(slotId)?.let { database.schedule().deleteSlot(it) }
    }

    suspend fun slotTimes(): List<Int> = database.schedule().slotList().map { it.minuteOfDay }
}
