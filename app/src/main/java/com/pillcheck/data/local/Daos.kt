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

data class EventWithLines(
    @Embedded val event: DoseEventEntity,
    @Relation(parentColumn = "id", entityColumn = "eventId")
    val lines: List<DoseLineEntity>,
)

@Dao
interface MedicationDao {
    @Upsert
    suspend fun upsert(med: MedicationEntity)

    @Query("SELECT * FROM medications WHERE active = 1 ORDER BY name")
    fun observeActive(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications ORDER BY name")
    suspend fun all(): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE active = 1")
    suspend fun active(): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE id = :id")
    suspend fun byId(id: String): MedicationEntity?

    @Query("UPDATE medications SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: String)

    @Query("UPDATE medications SET countOnHand = :count WHERE id = :id")
    suspend fun setCount(id: String, count: Double)

    @Query("UPDATE medications SET refillPromptedOn = :epochDay WHERE id = :id")
    suspend fun setRefillPromptedOn(id: String, epochDay: Long?)

    @Upsert
    suspend fun upsertReference(reference: MedReferenceEntity)

    @Query("SELECT * FROM med_references")
    suspend fun allReferences(): List<MedReferenceEntity>

    @Query("SELECT COUNT(*) FROM med_references WHERE medId = :medId")
    suspend fun referenceCount(medId: String): Int

    @Query("SELECT medId, COUNT(*) AS count FROM med_references GROUP BY medId")
    suspend fun referenceCounts(): List<ReferenceCount>

    @Query("SELECT * FROM med_references WHERE medId = :medId ORDER BY capturedAt")
    suspend fun referencesFor(medId: String): List<MedReferenceEntity>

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

data class ReferenceCount(val medId: String, val count: Int)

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
    @Query("SELECT * FROM dose_slots WHERE active = 1 ORDER BY minuteOfDay")
    fun observeActiveSlots(): Flow<List<SlotWithItems>>

    @Transaction
    @Query("SELECT * FROM dose_slots WHERE active = 1 ORDER BY minuteOfDay")
    suspend fun activeSlots(): List<SlotWithItems>

    @Transaction
    @Query("SELECT * FROM dose_slots WHERE id = :id")
    suspend fun slot(id: String): SlotWithItems?

    @Query("UPDATE dose_slots SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: String)
}

@Dao
interface DoseLogDao {
    @Upsert
    suspend fun upsertEvent(event: DoseEventEntity)

    @Upsert
    suspend fun upsertLines(lines: List<DoseLineEntity>)

    @Transaction
    suspend fun saveEvent(event: DoseEventEntity, lines: List<DoseLineEntity>) {
        upsertEvent(event)
        if (lines.isNotEmpty()) upsertLines(lines)
    }

    @Transaction
    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun byId(id: String): EventWithLines?

    @Transaction
    @Query(
        "SELECT * FROM dose_events WHERE scheduledAt >= :from AND scheduledAt < :to " +
            "ORDER BY scheduledAt",
    )
    fun observeBetween(from: Long, to: Long): Flow<List<EventWithLines>>

    @Transaction
    @Query(
        "SELECT * FROM dose_events WHERE scheduledAt >= :from AND scheduledAt < :to " +
            "ORDER BY scheduledAt",
    )
    suspend fun between(from: Long, to: Long): List<EventWithLines>

    @Transaction
    @Query("SELECT * FROM dose_events ORDER BY scheduledAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<EventWithLines>>

    @Transaction
    @Query("SELECT * FROM dose_events WHERE scheduledAt < :before ORDER BY scheduledAt DESC LIMIT 1")
    suspend fun mostRecentBefore(before: Long): EventWithLines?

    @Query("SELECT id FROM dose_events")
    suspend fun allIds(): List<String>

    @Query("SELECT COUNT(*) FROM dose_events")
    suspend fun count(): Int
}

@Dao
interface AlarmStateDao {
    @Upsert
    suspend fun upsert(state: AlarmStateEntity)

    @Query("SELECT * FROM alarm_state WHERE eventId = :eventId")
    suspend fun byId(eventId: String): AlarmStateEntity?

    @Query("SELECT * FROM alarm_state")
    suspend fun all(): List<AlarmStateEntity>

    @Query("SELECT * FROM alarm_state")
    fun observeAll(): Flow<List<AlarmStateEntity>>

    @Query("SELECT * FROM alarm_state WHERE waitingForHome = 1")
    suspend fun waitingForHome(): List<AlarmStateEntity>

    @Query("DELETE FROM alarm_state WHERE eventId = :eventId")
    suspend fun delete(eventId: String)

    @Query("DELETE FROM alarm_state")
    suspend fun deleteAll()
}

@Dao
interface DoseSignatureDao {
    @Upsert
    suspend fun upsert(signature: DoseSignatureEntity)

    @Query("SELECT * FROM dose_signatures WHERE slotId = :slotId")
    suspend fun bySlot(slotId: String): DoseSignatureEntity?

    @Query("DELETE FROM dose_signatures WHERE slotId = :slotId")
    suspend fun delete(slotId: String)
}

@Dao
interface PlaceDao {
    @Upsert
    suspend fun upsert(place: PlaceEntity)

    @Query("SELECT * FROM places ORDER BY isTravel, createdAt DESC")
    fun observeAll(): Flow<List<PlaceEntity>>

    @Query("SELECT * FROM places")
    suspend fun all(): List<PlaceEntity>

    @Query("SELECT * FROM places WHERE isTravel = 0 LIMIT 1")
    suspend fun home(): PlaceEntity?

    @Query("SELECT * FROM places WHERE isTravel = 1 LIMIT 1")
    suspend fun travelHome(): PlaceEntity?

    @Query("DELETE FROM places WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM places WHERE isTravel = 1")
    suspend fun clearTravelHomes()

    @Upsert
    suspend fun upsertPrompt(prompt: TravelPromptEntity)

    @Query("SELECT * FROM travel_prompts WHERE locationKey = :key")
    suspend fun prompt(key: String): TravelPromptEntity?
}

@Dao
interface OrganizerDao {
    @Upsert
    suspend fun upsert(organizer: OrganizerEntity)

    @Query("SELECT * FROM organizer WHERE id = 1")
    fun observe(): Flow<OrganizerEntity?>

    @Query("SELECT * FROM organizer WHERE id = 1")
    suspend fun current(): OrganizerEntity?

    @Upsert
    suspend fun upsertCompartments(compartments: List<OrganizerCompartmentEntity>)

    @Query("DELETE FROM organizer_compartments")
    suspend fun clearCompartments()

    @Query("SELECT * FROM organizer_compartments ORDER BY dayIndex, orderIndex")
    suspend fun compartments(): List<OrganizerCompartmentEntity>

    @Query("SELECT * FROM organizer_compartments ORDER BY dayIndex, orderIndex")
    fun observeCompartments(): Flow<List<OrganizerCompartmentEntity>>

    @Query("UPDATE organizer_compartments SET needsRecheck = :needsRecheck WHERE slotId = :slotId")
    suspend fun markSlotForRecheck(slotId: String, needsRecheck: Boolean)

    @Query("UPDATE organizer_compartments SET needsRecheck = 0")
    suspend fun clearRechecks()
}

@Dao
interface SmsDao {
    @Upsert
    suspend fun upsertRecipient(recipient: SmsRecipientEntity)

    @Query("SELECT * FROM sms_recipients ORDER BY label, number")
    fun observeRecipients(): Flow<List<SmsRecipientEntity>>

    @Query("SELECT * FROM sms_recipients")
    suspend fun recipients(): List<SmsRecipientEntity>

    @Query("DELETE FROM sms_recipients WHERE id = :id")
    suspend fun deleteRecipient(id: String)

    @Upsert
    suspend fun upsertOutbound(text: OutboundTextEntity)

    @Query("SELECT * FROM outbound_texts WHERE sentAt IS NULL ORDER BY queuedAt LIMIT 100")
    suspend fun pending(): List<OutboundTextEntity>

    @Query("UPDATE outbound_texts SET sentAt = :sentAt WHERE id = :id")
    suspend fun markSent(id: String, sentAt: Long)

    @Query("UPDATE outbound_texts SET attempts = attempts + 1, lastError = :error WHERE id = :id")
    suspend fun markAttempt(id: String, error: String?)

    @Query("DELETE FROM outbound_texts WHERE sentAt IS NOT NULL AND sentAt < :before")
    suspend fun purgeSent(before: Long)

    @Query("SELECT * FROM outbound_texts ORDER BY queuedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<OutboundTextEntity>>
}
