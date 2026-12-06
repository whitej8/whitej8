package com.dosed.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.dosed.data.db.entities.CaregiverEntity
import com.dosed.data.db.entities.OrganizerCompartmentEntity
import com.dosed.data.db.entities.OrganizerEntity
import com.dosed.data.db.entities.OutboundMessageEntity
import com.dosed.data.db.entities.PlaceEntity
import com.dosed.domain.OutboundState
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaceDao {

    @Query("SELECT * FROM places LIMIT 1")
    fun home(): Flow<PlaceEntity?>

    @Query("SELECT * FROM places LIMIT 1")
    suspend fun homeNow(): PlaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(place: PlaceEntity): Long

    @Query("DELETE FROM places")
    suspend fun clear()
}

@Dao
interface OrganizerDao {

    @Query("SELECT * FROM organizer LIMIT 1")
    fun box(): Flow<OrganizerEntity?>

    @Query("SELECT * FROM organizer LIMIT 1")
    suspend fun boxNow(): OrganizerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBox(organizer: OrganizerEntity): Long

    @Query(
        """
        SELECT * FROM organizer_compartments WHERE organizerId = :organizerId
        ORDER BY rowIndex, columnIndex
        """,
    )
    fun compartments(organizerId: Long): Flow<List<OrganizerCompartmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCompartments(compartments: List<OrganizerCompartmentEntity>)

    @Query("DELETE FROM organizer_compartments WHERE organizerId = :organizerId")
    suspend fun clearCompartments(organizerId: Long)
}

@Dao
interface CaregiverDao {

    /** The model holds a list; setup asks for one and shows no list (SPEC.md section 6). */
    @Query("SELECT * FROM caregivers ORDER BY sortOrder, id")
    fun all(): Flow<List<CaregiverEntity>>

    @Query("SELECT * FROM caregivers ORDER BY sortOrder, id")
    suspend fun list(): List<CaregiverEntity>

    @Query("SELECT * FROM caregivers ORDER BY sortOrder, id LIMIT 1")
    fun first(): Flow<CaregiverEntity?>

    @Insert
    suspend fun insert(caregiver: CaregiverEntity): Long

    @Update
    suspend fun update(caregiver: CaregiverEntity)

    @Delete
    suspend fun delete(caregiver: CaregiverEntity)
}

@Dao
interface OutboxDao {

    @Query("SELECT * FROM outbound_messages ORDER BY createdUtcMillis DESC")
    fun all(): Flow<List<OutboundMessageEntity>>

    /** What the sender picks up: pending, and due. */
    @Query(
        """
        SELECT * FROM outbound_messages
        WHERE state = 'PENDING'
          AND (nextAttemptUtcMillis IS NULL OR nextAttemptUtcMillis <= :nowUtcMillis)
        ORDER BY createdUtcMillis
        """,
    )
    suspend fun due(nowUtcMillis: Long): List<OutboundMessageEntity>

    /**
     * A send that gave up entirely. Today says so, because an alert that silently failed is the
     * worst failure this app can have: silence is indistinguishable from a dose taken on time.
     */
    @Query("SELECT COUNT(*) FROM outbound_messages WHERE state = 'FAILED'")
    fun failedCount(): Flow<Int>

    /** One row, for the carrier's verdict on a picture message coming back later. */
    @Query("SELECT * FROM outbound_messages WHERE id = :id")
    suspend fun byId(id: Long): OutboundMessageEntity?

    @Insert
    suspend fun insert(message: OutboundMessageEntity): Long

    @Update
    suspend fun update(message: OutboundMessageEntity)

    @Query(
        """
        UPDATE outbound_messages
        SET state = :state, attempts = :attempts, nextAttemptUtcMillis = :nextAttemptUtcMillis,
            sentUtcMillis = :sentUtcMillis, lastError = :lastError
        WHERE id = :id
        """,
    )
    suspend fun mark(
        id: Long,
        state: OutboundState,
        attempts: Int,
        nextAttemptUtcMillis: Long?,
        sentUtcMillis: Long?,
        lastError: String?,
    )
}
