package com.pillcheck.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val strength: String,
    val color: String?,
    val shape: String?,
    val imprint: String?,
    val halfPillAllowed: Boolean,
    val active: Boolean,
    val createdAt: Long,
)

/**
 * One enrolled reference photo. Embeddings and the raw features never leave the phone and are
 * never written to Firestore.
 */
@Entity(
    tableName = "med_references",
    foreignKeys = [
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medId")],
)
data class MedReferenceEntity(
    @PrimaryKey val id: String,
    val medId: String,
    val photoUri: String,
    /** Float32 little-endian embedding vector. */
    val embedding: ByteArray,
    /** Flattened Lab histogram, float32 little-endian. */
    val labHistogram: ByteArray,
    val aspectRatio: Float,
    val circularity: Float,
    /** Longest pill axis as a fraction of palm width, so distance to camera cancels out. */
    val relativeSize: Float,
    val capturedAt: Long,
) {
    override fun equals(other: Any?): Boolean = other is MedReferenceEntity && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

/** A pair of meds the lookalike check could not separate; only their total count is checked. */
@Entity(tableName = "lookalike_pairs", primaryKeys = ["medIdA", "medIdB"])
data class LookalikePairEntity(
    val medIdA: String,
    val medIdB: String,
    val distance: Float,
    val detectedAt: Long,
)

@Entity(tableName = "dose_slots")
data class DoseSlotEntity(
    @PrimaryKey val id: String,
    val label: String,
    /** Minutes since local midnight. Stored wall-clock so the schedule follows local time. */
    val minuteOfDay: Int,
    /** Bitmask, MONDAY = bit 0 .. SUNDAY = bit 6. */
    val daysOfWeekMask: Int,
    val earlyWindowMinutes: Int,
    val alertDelayOverrideMinutes: Int?,
    val hardDeadlineMinutes: Int,
    val active: Boolean,
    val sortOrder: Int,
)

@Entity(
    tableName = "dose_slot_items",
    primaryKeys = ["slotId", "medId"],
    foreignKeys = [
        ForeignKey(
            entity = DoseSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medId")],
)
data class DoseSlotItemEntity(
    val slotId: String,
    val medId: String,
    val qty: Int,
)

@Entity(
    tableName = "dose_events",
    indices = [Index("slotId"), Index("scheduledAt"), Index("synced")],
)
data class DoseEventEntity(
    @PrimaryKey val id: String,
    val slotId: String?,
    val scheduledAt: Long?,
    val status: String,
    val loggedAt: Long?,
    val deviceTime: Long?,
    val serverTime: Long?,
    val nextAlarmAt: Long?,
    val hardDeadlineAt: Long?,
    val homeArrivalAt: Long?,
    val reason: String?,
    val reasonNote: String?,
    /** JSON, patient phone only. Stripped before anything is relayed. */
    val matchDetailJson: String?,
    /** Local content URI, patient phone only. Deleted after the retention window. */
    val photoUri: String?,
    val retakeCount: Int,
    val synced: Boolean,
)

@Entity(tableName = "household")
data class HouseholdEntity(
    @PrimaryKey val id: String,
    val patientUid: String,
    val watcherUid: String?,
    val pairedAt: Long,
    val unpairedAt: Long?,
)

/** Real home and trip homes. Patient phone only; never synced, never backed up. */
@Entity(tableName = "home_places")
data class HomePlaceEntity(
    @PrimaryKey val id: String,
    val label: String,
    val wifiSsid: String?,
    val wifiBssid: String?,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Float,
    val bluetoothDeviceAddress: String?,
    val isTrip: Boolean,
    val expiresAt: Long?,
    val createdAt: Long,
)

/**
 * Schedule edits, so a moved dose reads as moved on the watcher phone instead of missed.
 */
@Entity(tableName = "schedule_changes")
data class ScheduleChangeEntity(
    @PrimaryKey val id: String,
    val description: String,
    val changedAt: Long,
    val synced: Boolean,
)

/** Remembers the last trip-home prompt so she is asked at most once a day. */
@Entity(tableName = "trip_prompts")
data class TripPromptEntity(
    @PrimaryKey val wifiSsid: String,
    val promptedAt: Long,
    val dismissed: Boolean,
)
