package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** The pill box: a grid, configurable, 7 by 1 by default (SPEC.md sections 11 and 13). */
@Entity(tableName = "organizer")
data class OrganizerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rows: Int = 7,
    val columns: Int = 1,
    val label: String = "Pill box",
)

/**
 * One compartment, and which dose time it holds.
 *
 * Filling it consumes nothing: it moves pills from the bottle to the box, which is exactly what
 * makes a reorder visible at that moment (SPEC.md sections 11 and 12).
 */
@Entity(
    tableName = "organizer_compartments",
    foreignKeys = [
        ForeignKey(
            entity = OrganizerEntity::class,
            parentColumns = ["id"],
            childColumns = ["organizerId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("organizerId"),
        Index("slotId"),
        Index(value = ["organizerId", "rowIndex", "columnIndex"], unique = true),
    ],
)
data class OrganizerCompartmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val organizerId: Long,
    val rowIndex: Int,
    val columnIndex: Int,
    val slotId: Long? = null,
    val filledUtcMillis: Long? = null,
)
