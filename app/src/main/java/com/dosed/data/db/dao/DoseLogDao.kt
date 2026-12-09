package com.dosed.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.dosed.data.db.entities.AlarmStateEntity
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.data.db.entities.DoseLineEntity
import com.dosed.data.db.entities.DoseSignatureEntity
import com.dosed.domain.DoseStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DoseLogDao {

    @Query("SELECT * FROM dose_events WHERE status = 'OPEN' ORDER BY scheduledUtcMillis")
    fun open(): Flow<List<DoseEventEntity>>

    @Query("SELECT * FROM dose_events WHERE status = 'OPEN' ORDER BY scheduledUtcMillis")
    suspend fun openList(): List<DoseEventEntity>

    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun event(id: Long): DoseEventEntity?

    @Query("SELECT * FROM dose_events WHERE slotId = :slotId AND scheduledUtcMillis = :scheduled")
    suspend fun eventFor(slotId: Long, scheduled: Long): DoseEventEntity?

    /** The day log History reads. Read only (SPEC.md section 12). */
    @Query(
        """
        SELECT * FROM dose_events
        WHERE scheduledUtcMillis >= :fromUtcMillis AND scheduledUtcMillis < :toUtcMillis
        ORDER BY scheduledUtcMillis DESC
        """,
    )
    fun between(fromUtcMillis: Long, toUtcMillis: Long): Flow<List<DoseEventEntity>>

    /** Everything that has closed, newest first. What History reads and what an export carries. */
    @Query("SELECT * FROM dose_events WHERE status != 'OPEN' ORDER BY scheduledUtcMillis DESC")
    suspend fun allClosed(): List<DoseEventEntity>

    /**
     * Everything settled since a moment, for the week that goes in the caregiver's text.
     *
     * Scheduled rather than closed: a dose belongs to the day it was due, not the day somebody
     * got round to correcting the log for it.
     */
    @Query(
        """
        SELECT * FROM dose_events
        WHERE status != 'OPEN' AND scheduledUtcMillis >= :fromUtcMillis
        ORDER BY scheduledUtcMillis
        """,
    )
    suspend fun closedSince(fromUtcMillis: Long): List<DoseEventEntity>

    @Query("SELECT * FROM dose_events ORDER BY scheduledUtcMillis DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<DoseEventEntity>>

    @Insert
    suspend fun insertEvent(event: DoseEventEntity): Long

    @Update
    suspend fun updateEvent(event: DoseEventEntity)

    /**
     * Throw an event away, lines and alarm state with it, both of which cascade.
     *
     * The only caller is the coordinator discarding a dose for a time that was never finished
     * being set up. Nothing that happened is deleted by this: an event is created when a dose
     * time comes round, before anybody has done anything about it, and one for a dose time with
     * no medicines in it is a row the app invented. Closing a dose is [close], and that is what
     * every real dose goes through.
     */
    @Query("DELETE FROM dose_events WHERE id = :id")
    suspend fun deleteEvent(id: Long)

    @Query(
        """
        UPDATE dose_events
        SET status = :status, closedUtcMillis = :closedUtcMillis,
            clearedByHand = :clearedByHand, checkVerdict = :checkVerdict, photoPath = :photoPath
        WHERE id = :id
        """,
    )
    suspend fun close(
        id: Long,
        status: DoseStatus,
        closedUtcMillis: Long,
        clearedByHand: Boolean,
        checkVerdict: String?,
        photoPath: String?,
    )

    /**
     * The one tap in History that records a missed dose as taken late. A log correction, not a
     * reopening: nothing is sent, because the missed message already went (SPEC.md section 3).
     */
    @Query(
        """
        UPDATE dose_events SET status = 'RECORDED_LATE', closedUtcMillis = :closedUtcMillis
        WHERE id = :id AND status = 'MISSED'
        """,
    )
    suspend fun recordLate(id: Long, closedUtcMillis: Long)

    /** Override photos are deleted at their retention; the row keeps what the check said. */
    @Query(
        """
        SELECT * FROM dose_events
        WHERE photoPath IS NOT NULL AND closedUtcMillis < :beforeUtcMillis
        """,
    )
    suspend fun photosOlderThan(beforeUtcMillis: Long): List<DoseEventEntity>

    @Query("UPDATE dose_events SET photoPath = NULL WHERE id = :id")
    suspend fun clearPhotoPath(id: Long)

    // Per-medicine detail.

    @Query("SELECT * FROM dose_lines WHERE eventId = :eventId")
    suspend fun lines(eventId: Long): List<DoseLineEntity>

    @Query("SELECT * FROM dose_lines WHERE eventId = :eventId")
    fun observeLines(eventId: Long): Flow<List<DoseLineEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putLines(lines: List<DoseLineEntity>)

    // The live state of a dose in flight. Deleted when the dose closes.

    @Query("SELECT * FROM alarm_state WHERE eventId = :eventId")
    suspend fun alarmState(eventId: Long): AlarmStateEntity?

    @Query("SELECT * FROM alarm_state")
    suspend fun allAlarmState(): List<AlarmStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAlarmState(state: AlarmStateEntity): Long

    @Query("DELETE FROM alarm_state WHERE eventId = :eventId")
    suspend fun deleteAlarmState(eventId: Long)

    /**
     * Is any dose being held for home? HomeMonitorService stops itself the moment nothing is
     * waiting, and the timed check cancels itself the first time it finds nothing (section 10).
     */
    @Query("SELECT COUNT(*) FROM alarm_state WHERE waitingForHome = 1")
    suspend fun waitingForHomeCount(): Int

    // The learned signature, demoted on purpose.

    @Query("SELECT * FROM dose_signatures WHERE slotId = :slotId")
    suspend fun signature(slotId: Long): DoseSignatureEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSignature(signature: DoseSignatureEntity): Long

    /** A changed dose resets its signature: the learned handful was the old prescription's. */
    @Query("DELETE FROM dose_signatures WHERE slotId = :slotId")
    suspend fun resetSignature(slotId: Long)
}
