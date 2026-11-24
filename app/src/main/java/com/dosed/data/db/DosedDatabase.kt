package com.dosed.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.dosed.data.db.dao.CaregiverDao
import com.dosed.data.db.dao.DoseLogDao
import com.dosed.data.db.dao.MedicineDao
import com.dosed.data.db.dao.OrganizerDao
import com.dosed.data.db.dao.OutboxDao
import com.dosed.data.db.dao.PlaceDao
import com.dosed.data.db.dao.ScheduleDao
import com.dosed.data.db.entities.AlarmStateEntity
import com.dosed.data.db.entities.CaregiverEntity
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.data.db.entities.DoseLineEntity
import com.dosed.data.db.entities.DoseSignatureEntity
import com.dosed.data.db.entities.DoseSlotEntity
import com.dosed.data.db.entities.DoseSlotItemEntity
import com.dosed.data.db.entities.LookalikePairEntity
import com.dosed.data.db.entities.MedReferenceEntity
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.data.db.entities.OrganizerCompartmentEntity
import com.dosed.data.db.entities.OrganizerEntity
import com.dosed.data.db.entities.OutboundMessageEntity
import com.dosed.data.db.entities.PlaceEntity

/**
 * Schema **version 1**, written directly in the shape SPEC.md section 15 asks for. This is a new
 * app with no existing install, so there is no migration history to carry and no column that
 * exists only because something used to need it.
 *
 * **There is no destructive fallback and there must never be one.** From the first real install
 * onwards, the rows this would drop are someone's medicines and their reference photographs, and
 * re-taking those means photographing every pill on both faces again. A schema change gets a real
 * migration, held to this standard: stage a database at the old version, run the upgrade, confirm
 * the rows survived.
 */
@Database(
    version = 1,
    exportSchema = true,
    entities = [
        MedicationEntity::class,
        MedReferenceEntity::class,
        LookalikePairEntity::class,
        DoseSlotEntity::class,
        DoseSlotItemEntity::class,
        DoseEventEntity::class,
        DoseLineEntity::class,
        AlarmStateEntity::class,
        DoseSignatureEntity::class,
        PlaceEntity::class,
        OrganizerEntity::class,
        OrganizerCompartmentEntity::class,
        CaregiverEntity::class,
        OutboundMessageEntity::class,
    ],
)
@TypeConverters(Converters::class)
abstract class DosedDatabase : RoomDatabase() {

    abstract fun medicines(): MedicineDao
    abstract fun schedule(): ScheduleDao
    abstract fun doseLog(): DoseLogDao
    abstract fun places(): PlaceDao
    abstract fun organizer(): OrganizerDao
    abstract fun caregivers(): CaregiverDao
    abstract fun outbox(): OutboxDao

    companion object {
        const val NAME = "dosed.db"

        fun open(context: Context): DosedDatabase =
            Room.databaseBuilder(context, DosedDatabase::class.java, NAME)
                // Nothing else goes on this builder. In particular, never
                // fallbackToDestructiveMigration: an upgrade that cannot be performed must fail
                // loudly rather than silently delete the medicines and the reference photographs.
                .build()
    }
}
