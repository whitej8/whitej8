package com.dosed.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.dosed.data.db.entities.DoseSlotEntity
import com.dosed.data.db.entities.DoseSlotItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {

    /** Every dose time, in the order the day runs. No dose time is special. */
    @Query("SELECT * FROM dose_slots ORDER BY minuteOfDay, sortOrder")
    fun slots(): Flow<List<DoseSlotEntity>>

    @Query("SELECT * FROM dose_slots ORDER BY minuteOfDay, sortOrder")
    suspend fun slotList(): List<DoseSlotEntity>

    @Query("SELECT * FROM dose_slots WHERE id = :id")
    suspend fun slot(id: Long): DoseSlotEntity?

    @Insert
    suspend fun insertSlot(slot: DoseSlotEntity): Long

    @Update
    suspend fun updateSlot(slot: DoseSlotEntity)

    @Delete
    suspend fun deleteSlot(slot: DoseSlotEntity)

    @Query("SELECT * FROM dose_slot_items WHERE slotId = :slotId")
    fun itemsFor(slotId: Long): Flow<List<DoseSlotItemEntity>>

    @Query("SELECT * FROM dose_slot_items WHERE slotId = :slotId")
    suspend fun itemList(slotId: Long): List<DoseSlotItemEntity>

    @Query("SELECT * FROM dose_slot_items")
    fun allItems(): Flow<List<DoseSlotItemEntity>>

    @Query("SELECT * FROM dose_slot_items")
    suspend fun allItemsNow(): List<DoseSlotItemEntity>

    @Query("SELECT * FROM dose_slot_items WHERE id = :itemId")
    suspend fun itemById(itemId: Long): DoseSlotItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putItem(item: DoseSlotItemEntity): Long

    @Delete
    suspend fun deleteItem(item: DoseSlotItemEntity)

    /** Different amounts at different times is normal, so this is per item, never per medicine. */
    @Query("UPDATE dose_slot_items SET count = :count WHERE id = :itemId")
    suspend fun setCount(itemId: Long, count: Int)

    /** Drag a medicine from one dose time to another (SPEC.md section 8). */
    @Query("UPDATE dose_slot_items SET slotId = :toSlotId WHERE id = :itemId")
    suspend fun moveItem(itemId: Long, toSlotId: Long)

    /** Unscheduled: in no dose time at all, which is what as-needed looks like. */
    @Query(
        """
        SELECT COUNT(*) FROM dose_slot_items WHERE medicationId = :medicationId
        """,
    )
    suspend fun slotCountFor(medicationId: Long): Int
}
