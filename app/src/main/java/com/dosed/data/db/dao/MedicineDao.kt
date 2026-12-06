package com.dosed.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.dosed.data.db.entities.LookalikePairEntity
import com.dosed.data.db.entities.MedReferenceEntity
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.domain.ReferenceFace
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicineDao {

    @Query("SELECT * FROM medications ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications WHERE active = 1 ORDER BY name COLLATE NOCASE")
    fun active(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications WHERE id = :id")
    fun observe(id: Long): Flow<MedicationEntity?>

    @Query("SELECT * FROM medications WHERE active = 1 ORDER BY name COLLATE NOCASE")
    suspend fun activeList(): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE id = :id")
    suspend fun byId(id: Long): MedicationEntity?

    @Insert
    suspend fun insert(medication: MedicationEntity): Long

    @Insert
    suspend fun insertAll(medications: List<MedicationEntity>): List<Long>

    @Update
    suspend fun update(medication: MedicationEntity)

    @Delete
    suspend fun delete(medication: MedicationEntity)

    /** The one drag that moves a medicine between the two contents groups (SPEC.md section 8). */
    @Query("UPDATE medications SET requiresImage = :requiresImage WHERE id = :id")
    suspend fun setRequiresImage(id: Long, requiresImage: Boolean)

    /** Set when the first photograph of a pill turns out not to be enough on its own. */
    @Query("UPDATE medications SET needsBackFace = :needed WHERE id = :id")
    suspend fun setNeedsBackFace(id: Long, needed: Boolean)

    // Reference photographs.

    @Query("SELECT * FROM med_references WHERE medicationId = :medicationId")
    fun referencesFor(medicationId: Long): Flow<List<MedReferenceEntity>>

    @Query("SELECT * FROM med_references WHERE medicationId = :medicationId")
    suspend fun referenceList(medicationId: Long): List<MedReferenceEntity>

    @Query("SELECT * FROM med_references")
    suspend fun allReferences(): List<MedReferenceEntity>

    /**
     * Retaking replaces. A refill that looks different makes the old photo wrong rather than
     * extra, so one face of one medicine is one row (SPEC.md section 9).
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putReference(reference: MedReferenceEntity): Long

    @Query(
        "DELETE FROM med_references WHERE medicationId = :medicationId AND shape = :shape " +
            "AND face = :face",
    )
    suspend fun deleteReference(medicationId: Long, face: ReferenceFace, shape: Int = 0)

    /**
     * How many medicines in this dose time still have no reference photograph.
     *
     * A dose containing one of these cannot pass its check, because there is nothing to match
     * against, so sounding an alarm for it offers no way out but clearing it by hand. At 8 AM
     * the alarm went off for a dose whose pills had never been photographed, which made it
     * impossible to clear properly (user, 2026-12-04).
     */
    @Query(
        """
        SELECT COUNT(*) FROM medications m
        INNER JOIN dose_slot_items i ON i.medicationId = m.id
        WHERE i.slotId = :slotId AND m.active = 1 AND m.requiresImage = 1
          AND (
                SELECT COUNT(*) FROM med_references r
                WHERE r.medicationId = m.id AND r.shape = 0
              ) < (CASE WHEN m.needsBackFace = 1 THEN 2 ELSE 1 END)
        """,
    )
    suspend fun unphotographedIn(slotId: Long): Int

    /** Every shape this medicine has been photographed in, lowest first. */
    @Query("SELECT DISTINCT shape FROM med_references WHERE medicationId = :medicationId ORDER BY shape")
    suspend fun shapesOf(medicationId: Long): List<Int>

    @Query("DELETE FROM med_references WHERE medicationId = :medicationId AND shape = :shape")
    suspend fun deleteShape(medicationId: Long, shape: Int)

    /**
     * Which medicines in a dose are still missing a face. Reference photos are required for any
     * medicine in a dose, so this is what the walkthrough works through.
     */
    @Query(
        """
        SELECT DISTINCT m.* FROM medications m
        INNER JOIN dose_slot_items i ON i.medicationId = m.id
        WHERE m.active = 1 AND m.requiresImage = 1
          AND (
                SELECT COUNT(*) FROM med_references r
                WHERE r.medicationId = m.id AND r.shape = 0
              ) < (CASE WHEN m.needsBackFace = 1 THEN 2 ELSE 1 END)
        ORDER BY m.name COLLATE NOCASE
        """,
    )
    fun needingReferences(): Flow<List<MedicationEntity>>

    // Lookalikes.

    @Query("SELECT * FROM lookalike_pairs")
    fun lookalikes(): Flow<List<LookalikePairEntity>>

    @Query("SELECT * FROM lookalike_pairs")
    suspend fun lookalikePairsNow(): List<LookalikePairEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putLookalike(pair: LookalikePairEntity): Long

    @Query("DELETE FROM lookalike_pairs WHERE medicationIdA = :id OR medicationIdB = :id")
    suspend fun clearLookalikesFor(id: Long)
}
