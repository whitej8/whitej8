package com.dosed

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dosed.data.db.DosedDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The upgrade to version 6, run on a staged version 5 database.
 *
 * The database's own documentation sets this standard and this is the first migration to meet it,
 * because it is the first that does more than add a column: the unique index on `med_references`
 * has to be rebuilt, since the old one allowed exactly one row per face and the point of the
 * change is more than one. An index rebuild that went wrong would take somebody's reference
 * photographs with it, and re-taking those means photographing every pill again.
 */
@RunWith(RobolectricTestRunner::class)
// Robolectric 4.13 runs up to API 34 and the app targets 35, so the staged database runs on 34.
// Nothing here is version-dependent: it is SQLite, three added columns and an index.
@Config(sdk = [34])
class MigrationTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** `med_references` exactly as version 5 had it, index name included. */
    private val versionFive = listOf(
        """
        CREATE TABLE IF NOT EXISTS `med_references` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `medicationId` INTEGER NOT NULL,
            `face` TEXT NOT NULL,
            `path` TEXT NOT NULL,
            `capturedAtUtcMillis` INTEGER NOT NULL
        )
        """,
        "CREATE INDEX `index_med_references_medicationId` ON `med_references` (`medicationId`)",
        "CREATE UNIQUE INDEX `index_med_references_medicationId_face` " +
            "ON `med_references` (`medicationId`, `face`)",
    )

    private fun stagedAtFive(): SupportSQLiteDatabase {
        val file = File(context.cacheDir, "migration-test.db")
        file.delete()
        val configuration = SupportSQLiteOpenHelper.Configuration
            .builder(context)
            .name(file.absolutePath)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        versionFive.forEach(db::execSQL)
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int,
                    ) = Unit
                },
            )
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(configuration).writableDatabase
    }

    private fun SupportSQLiteDatabase.photograph(medicineId: Long, face: String) = execSQL(
        "INSERT INTO med_references (medicationId, face, path, capturedAtUtcMillis) " +
            "VALUES ($medicineId, '$face', '/data/medicine-$medicineId-$face.jpg', 1764800000000)",
    )

    @Test
    fun `every reference photograph survives the upgrade`() {
        val db = stagedAtFive()
        db.photograph(1, "FRONT")
        db.photograph(1, "BACK")
        db.photograph(2, "FRONT")

        DosedDatabase.MIGRATION_5_6.migrate(db)

        db.query("SELECT medicationId, face, shape, widthMm, lengthMm FROM med_references ORDER BY id")
            .use { rows ->
                assertEquals(3, rows.count)
                rows.moveToFirst()
                assertEquals(1L, rows.getLong(0))
                assertEquals("FRONT", rows.getString(1))
                // The only shape of that medicine, measured by nothing, which is the truth about
                // a photograph taken before there was a card in the frame.
                assertEquals(0, rows.getInt(2))
                assertNull(rows.getString(3))
                assertNull(rows.getString(4))
            }
        db.close()
    }

    @Test
    fun `after the upgrade one medicine can have two shapes of the same face`() {
        val db = stagedAtFive()
        db.photograph(1, "FRONT")
        DosedDatabase.MIGRATION_5_6.migrate(db)

        // The whole point of the new index: this insert is what the old one forbade.
        db.execSQL(
            "INSERT INTO med_references (medicationId, face, path, capturedAtUtcMillis, shape, " +
                "widthMm, lengthMm) VALUES (1, 'FRONT', '/data/shape1.jpg', 1764800000000, 1, " +
                "8.2, 11.4)",
        )

        db.query("SELECT COUNT(*) FROM med_references WHERE medicationId = 1").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
        }
        db.close()
    }

    @Test
    fun `one shape still holds one photograph per face`() {
        val db = stagedAtFive()
        db.photograph(1, "FRONT")
        DosedDatabase.MIGRATION_5_6.migrate(db)

        // Retaking replaces, and that rests on the index still being unique.
        val failed = runCatching { db.photograph(1, "FRONT") }
        assertTrue("a duplicate front face was allowed", failed.isFailure)
        db.close()
    }
}
