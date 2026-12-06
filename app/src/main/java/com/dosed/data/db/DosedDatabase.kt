package com.dosed.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
 * Schema **version 2**, written directly in the shape SPEC.md section 15 asks for. This is a new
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
    version = 6,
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
                // Real migrations and nothing else. In particular, never
                // fallbackToDestructiveMigration: an upgrade that cannot be performed must fail
                // loudly rather than silently delete the medicines and the reference photographs.
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                )
                .build()

        /**
         * Version 6: more than one shape per medicine, and the pill's size in millimetres.
         *
         * Three added columns, all with a default or nullable, so every reference photograph
         * already taken reads as what it is: the only shape of that medicine, measured by
         * nothing. Nothing is deleted and nothing is asked for again.
         *
         * The unique index has to be rebuilt, because the old one allowed one row per face and
         * the whole point is more than one. Dropping and recreating an index touches no rows.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `med_references` ADD COLUMN `shape` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL("ALTER TABLE `med_references` ADD COLUMN `widthMm` REAL")
                db.execSQL("ALTER TABLE `med_references` ADD COLUMN `lengthMm` REAL")
                db.execSQL("DROP INDEX IF EXISTS `index_med_references_medicationId_face`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_med_references_medicationId_shape_face` " +
                        "ON `med_references` (`medicationId`, `shape`, `face`)",
                )
            }
        }

        /**
         * Version 5 asks for the other side of a pill only when the first photograph says so.
         *
         * One added column, defaulting to 0. Every medicine already photographed keeps both its
         * faces: nothing is deleted and nothing is asked for again, because a medicine with two
         * references is already past what the walkthrough wants.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `medications` ADD COLUMN `needsBackFace` INTEGER NOT NULL " +
                        "DEFAULT 0",
                )
            }
        }

        /**
         * Version 4 adds the stated course, the day it started, and the refill-by date.
         *
         * Three added columns and nothing else: every medicine, every reference photograph and
         * the whole dose log survive it untouched, which is the only kind of migration this app
         * is allowed to have. They are all nullable, so every existing medicine reads as what it
         * is: no course stated, so it does not end, and no refill date, so nothing is said about
         * one.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `medications` ADD COLUMN `courseDays` INTEGER")
                db.execSQL("ALTER TABLE `medications` ADD COLUMN `courseStartedEpochDay` INTEGER")
                db.execSQL("ALTER TABLE `medications` ADD COLUMN `refillsByEpochDay` INTEGER")
            }
        }

        /**
         * Version 3 drops the network name and the router address, and gives a place a
         * fingerprint instead.
         *
         * Both were location data as far as Android is concerned, and reading them cost three
         * location permissions including the background one. Nothing is migrated across: a home
         * recorded as a name cannot be turned into a fingerprint without standing in the house,
         * so the row goes and the Home screen asks once more. That is a tap, where a silently
         * wrong home is a dose that never sounds again.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `known_networks`")
                db.execSQL("DROP TABLE IF EXISTS `places`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `places` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`label` TEXT NOT NULL, " +
                        "`fingerprint` TEXT)",
                )
            }
        }

        /**
         * Version 2 adds the networks this phone has been on, so the Home screen can offer a
         * place by name. It adds a table and touches nothing that already exists, which is why
         * every medicine, every photograph and the whole log survive it untouched.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `known_networks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`wifiName` TEXT NOT NULL, " +
                        "`routerId` TEXT, " +
                        "`lastSeenUtcMillis` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_known_networks_wifiName` " +
                        "ON `known_networks` (`wifiName`)",
                )
            }
        }
    }
}
