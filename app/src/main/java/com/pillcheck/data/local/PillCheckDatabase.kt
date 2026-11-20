package com.pillcheck.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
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
        /**
         * Prescription detail: who wrote it, the directions verbatim, the dates, and the day
         * the course ends.
         *
         * Written as a migration rather than a destructive fallback because the rows it would
         * drop are someone's medicines and their reference photographs. Reinstalling to get a
         * schema change is a bad trade at the best of times; doing it to a medicine list is
         * not a trade worth making.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE medications ADD COLUMN prescriber TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE medications ADD COLUMN instructions TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE medications ADD COLUMN sourceLine TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL("ALTER TABLE medications ADD COLUMN prescribedOn INTEGER")
                db.execSQL("ALTER TABLE medications ADD COLUMN daySupply INTEGER")
                db.execSQL("ALTER TABLE medications ADD COLUMN refills INTEGER")
                db.execSQL("ALTER TABLE medications ADD COLUMN endsOn INTEGER")
            }
        }

        fun build(context: Context): PillCheckDatabase =
            Room.databaseBuilder(context, PillCheckDatabase::class.java, "pillcheck.db")
                // Alarm receivers open the database on a background thread straight after
                // BOOT_COMPLETED; WAL keeps those reads off the writer's lock.
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
