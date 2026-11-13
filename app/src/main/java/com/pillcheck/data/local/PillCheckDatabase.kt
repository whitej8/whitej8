package com.pillcheck.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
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
        SmsRecipientEntity::class,
        OutboundTextEntity::class,
        TravelPromptEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class PillCheckDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun doseLogDao(): DoseLogDao
    abstract fun alarmStateDao(): AlarmStateDao
    abstract fun doseSignatureDao(): DoseSignatureDao
    abstract fun placeDao(): PlaceDao
    abstract fun organizerDao(): OrganizerDao
    abstract fun smsDao(): SmsDao

    companion object {
        fun build(context: Context): PillCheckDatabase =
            Room.databaseBuilder(context, PillCheckDatabase::class.java, "pillcheck.db")
                // Alarm receivers open the database on a background thread straight after
                // BOOT_COMPLETED; WAL keeps those reads off the writer's lock.
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
