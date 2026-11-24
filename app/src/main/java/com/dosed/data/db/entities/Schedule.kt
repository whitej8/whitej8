package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A dose time.
 *
 * Every dose time carries equal weight: no first dose, no anchor, no limit on how many a
 * prescription calls for (SPEC.md section 3). The day is a ring of these, each sized by its
 * neighbours, so nothing here records a dose's window; it is derived from the gap to the next one.
 */
@Entity(tableName = "dose_slots")
data class DoseSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** What it is called on the dose screen and in a caregiver message: "9:00 PM". */
    val name: String,
    /** Local time of day, in minutes from midnight. */
    val minuteOfDay: Int,
    /** Bitmask, bit 0 Monday through bit 6 Sunday. 0b1111111 is every day. */
    val daysOfWeek: Int = 0b1111111,
    val sortOrder: Int = 0,
)

/**
 * Which medicines a dose time contains, and how many of each.
 *
 * Different amounts at different times is normal: "1 then 2" lives here, as two rows with
 * different counts, and is never averaged (SPEC.md section 8).
 */
@Entity(
    tableName = "dose_slot_items",
    foreignKeys = [
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("slotId"),
        Index("medicationId"),
        Index(value = ["slotId", "medicationId"], unique = true),
    ],
)
data class DoseSlotItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slotId: Long,
    val medicationId: Long,
    val count: Int,
)
