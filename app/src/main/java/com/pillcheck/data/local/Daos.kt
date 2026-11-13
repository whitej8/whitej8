package com.pillcheck.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class SlotWithItems(
    @Embedded val slot: DoseSlotEntity,
    @Relation(parentColumn = "id", entityColumn = "slotId")
    val items: List<DoseSlotItemEntity>,
)

@Dao
interface MedicationDao {
    @Upsert
    suspend fun upsert(med: MedicationEntity)

    @Query("SELECT * FROM medications WHERE active = 1 ORDER BY name")
    fun observeActive(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications ORDER BY name")
    suspend fun all(): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE id = :id")
    suspend fun byId(id: String): MedicationEntity?

    @Query("UPDATE medications SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: String)

    @Upsert
    suspend fun upsertReference(reference: MedReferenceEntity)

    @Query("SELECT * FROM med_references")
    suspend fun allReferences(): List<MedReferenceEntity>

    @Query("SELECT * FROM med_references WHERE medId = :medId ORDER BY capturedAt")
    suspend fun referencesFor(medId: String): List<MedReferenceEntity>

    @Query("SELECT COUNT(*) FROM med_references WHERE medId = :medId")
    suspend fun referenceCount(medId: String): Int

    @Query("DELETE FROM med_references WHERE medId = :medId")
    suspend fun clearReferences(medId: String)

    @Query("DELETE FROM lookalike_pairs")
    suspend fun clearLookalikes()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLookalike(pair: LookalikePairEntity)

    @Query("SELECT * FROM lookalike_pairs")
    fun observeLookalikes(): Flow<List<LookalikePairEntity>>

    @Query("SELECT * FROM lookalike_pairs")
    suspend fun lookalikes(): List<LookalikePairEntity>
}

@Dao
interface ScheduleDao {
    @Upsert
    suspend fun upsertSlot(slot: DoseSlotEntity)

    @Upsert
    suspend fun upsertItems(items: List<DoseSlotItemEntity>)

    @Query("DELETE FROM dose_slot_items WHERE slotId = :slotId")
    suspend fun clearItems(slotId: String)

    @Transaction
    suspend fun saveSlot(slot: DoseSlotEntity, items: List<DoseSlotItemEntity>) {
        upsertSlot(slot)
        clearItems(slot.id)
        if (items.isNotEmpty()) upsertItems(items)
    }

    @Transaction
    @Query("SELECT * FROM dose_slots WHERE active = 1 ORDER BY minuteOfDay, sortOrder")
    fun observeActiveSlots(): Flow<List<SlotWithItems>>

    @Transaction
    @Query("SELECT * FROM dose_slots WHERE active = 1 ORDER BY minuteOfDay, sortOrder")
    suspend fun activeSlots(): List<SlotWithItems>

    @Transaction
    @Query("SELECT * FROM dose_slots ORDER BY minuteOfDay, sortOrder")
    suspend fun allSlots(): List<SlotWithItems>

    @Transaction
    @Query("SELECT * FROM dose_slots WHERE id = :id")
    suspend fun slot(id: String): SlotWithItems?

    @Query("UPDATE dose_slots SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: String)

    @Query("DELETE FROM dose_slots WHERE id NOT IN (:keepIds)")
    suspend fun deleteSlotsNotIn(keepIds: List<String>)

    @Upsert
    suspend fun upsertChange(change: ScheduleChangeEntity)

    @Query("SELECT * FROM schedule_changes ORDER BY changedAt DESC LIMIT 100")
    fun observeChanges(): Flow<List<ScheduleChangeEntity>>

    @Query("SELECT * FROM schedule_changes WHERE synced = 0")
    suspend fun unsyncedChanges(): List<ScheduleChangeEntity>

    @Query("UPDATE schedule_changes SET synced = 1 WHERE id = :id")
    suspend fun markChangeSynced(id: String)
}

@Dao
interface DoseEventDao {
    @Upsert
    suspend fun upsert(event: DoseEventEntity)

    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun byId(id: String): DoseEventEntity?

    @Query("SELECT * FROM dose_events WHERE slotId = :slotId AND scheduledAt = :scheduledAt")
    suspend fun forSlotAt(slotId: String, scheduledAt: Long): DoseEventEntity?

    @Query(
        "SELECT * FROM dose_events WHERE scheduledAt >= :from AND scheduledAt < :to " +
            "ORDER BY scheduledAt",
    )
    fun observeBetween(from: Long, to: Long): Flow<List<DoseEventEntity>>

    @Query(
        "SELECT * FROM dose_events WHERE (loggedAt >= :from OR scheduledAt >= :from) " +
            "ORDER BY COALESCE(scheduledAt, loggedAt) DESC LIMIT 500",
    )
    fun observeHistorySince(from: Long): Flow<List<DoseEventEntity>>

    @Query("SELECT * FROM dose_events WHERE status IN (:statuses)")
    suspend fun withStatus(statuses: List<String>): List<DoseEventEntity>

    @Query("SELECT id FROM dose_events WHERE status IN (:clearedStatuses)")
    suspend fun clearedIds(clearedStatuses: List<String>): List<String>

    @Query("SELECT * FROM dose_events WHERE synced = 0 ORDER BY COALESCE(loggedAt, scheduledAt)")
    suspend fun unsynced(): List<DoseEventEntity>

    @Query("UPDATE dose_events SET synced = 1, serverTime = :serverTime WHERE id = :id")
    suspend fun markSynced(id: String, serverTime: Long?)

    @Query("SELECT * FROM dose_events WHERE photoUri IS NOT NULL AND loggedAt < :before")
    suspend fun photosOlderThan(before: Long): List<DoseEventEntity>

    @Query("UPDATE dose_events SET photoUri = NULL WHERE id = :id")
    suspend fun clearPhoto(id: String)

    @Query("DELETE FROM dose_events")
    suspend fun deleteAll()
}

@Dao
interface HouseholdDao {
    @Upsert
    suspend fun upsert(household: HouseholdEntity)

    @Query("SELECT * FROM household LIMIT 1")
    fun observe(): Flow<HouseholdEntity?>

    @Query("SELECT * FROM household LIMIT 1")
    suspend fun current(): HouseholdEntity?

    @Query("DELETE FROM household")
    suspend fun clear()
}

@Dao
interface HomeDao {
    @Upsert
    suspend fun upsert(place: HomePlaceEntity)

    @Query("SELECT * FROM home_places ORDER BY isTrip, createdAt DESC")
    fun observeAll(): Flow<List<HomePlaceEntity>>

    @Query("SELECT * FROM home_places")
    suspend fun all(): List<HomePlaceEntity>

    @Query("SELECT * FROM home_places WHERE isTrip = 0 LIMIT 1")
    suspend fun realHome(): HomePlaceEntity?

    @Query("DELETE FROM home_places WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM home_places WHERE isTrip = 1 AND expiresAt IS NOT NULL AND expiresAt < :now")
    suspend fun purgeExpiredTrips(now: Long)

    @Upsert
    suspend fun upsertPrompt(prompt: TripPromptEntity)

    @Query("SELECT * FROM trip_prompts WHERE wifiSsid = :ssid")
    suspend fun prompt(ssid: String): TripPromptEntity?

    @Query("SELECT MAX(promptedAt) FROM trip_prompts")
    suspend fun lastPromptAt(): Long?
}
