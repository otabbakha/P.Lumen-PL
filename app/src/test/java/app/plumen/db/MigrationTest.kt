package app.plumen.db

import android.app.Application
import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Updates a database of version 0.3.1 (schema 2) with the app's own migrations. Room compares every
 * table, column and index with the entities when it opens the result and throws if one differs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationTest {
    private val v031 = listOf(
        "CREATE TABLE trips (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER NOT NULL, " +
            "distanceKm REAL NOT NULL, startOdo REAL, endOdo REAL, kwh REAL, fuelL REAL, avgSpeed REAL, startSoc REAL, endSoc REAL, startLat REAL, startLon REAL, " +
            "endLat REAL, endLon REAL, startAlt REAL, endAlt REAL, temp REAL, source TEXT NOT NULL, category TEXT NOT NULL)",
        "CREATE INDEX index_trips_startTs ON trips (startTs)",
        "CREATE INDEX index_trips_vehicleId ON trips (vehicleId)",
        "CREATE TABLE charges (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER, socStart REAL, " +
            "socEnd REAL, odometerKm REAL, kwh REAL, pricePerKwh REAL, latitude REAL, longitude REAL, kind TEXT NOT NULL, dc INTEGER, priceManual INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX index_charges_startTs ON charges (startTs)",
        "CREATE INDEX index_charges_vehicleId ON charges (vehicleId)",
        "CREATE TABLE alerts (`key` TEXT NOT NULL, vehicleId TEXT NOT NULL, text TEXT NOT NULL, type TEXT NOT NULL, active INTEGER NOT NULL, since INTEGER, " +
            "firstSeen INTEGER NOT NULL, PRIMARY KEY(`key`))",
        "CREATE TABLE kv (`key` TEXT NOT NULL, value TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(`key`))",
        "INSERT INTO trips (vehicleId, startTs, endTs, distanceKm, kwh, startSoc, endSoc, source, category) VALUES ('car', 1000, 1900, 12.5, 2.1, 80, 75, 'cloud', 'TAX')",
        "INSERT INTO trips (vehicleId, startTs, endTs, distanceKm, source, category) VALUES ('car', 3000, 3600, 4.0, 'live', 'PRIVATE')",
        "INSERT INTO charges (vehicleId, startTs, endTs, socStart, socEnd, kwh, pricePerKwh, kind, dc, priceManual) VALUES ('car', 5000, 9000, 40, 90, 22.9, 0.3, 'charge', 0, 1)",
    )

    @Test fun anUpdateFrom031KeepsEverything() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("plumen.db")
        ctx.openOrCreateDatabase("plumen.db", Context.MODE_PRIVATE, null).use { old -> v031.forEach(old::execSQL); old.version = 2 }
        val db = AppDatabase.create(ctx)
        try {
            runBlocking {
                assertEquals(
                    listOf(
                        Trip(id = 1, vehicleId = "car", startTs = 1000, endTs = 1900, distanceKm = 12.5, kwh = 2.1, startSoc = 80.0, endSoc = 75.0, category = TripCategory.TAX),
                        Trip(id = 2, vehicleId = "car", startTs = 3000, endTs = 3600, distanceKm = 4.0, source = "live"),
                    ),
                    db.trips().all("car"),
                )
                val c = db.charges().all("car").single()
                assertEquals(22.9, c.kwh!!, 0.0); assertEquals(0.3, c.pricePerKwh!!, 0.0); assertTrue(c.priceManual); assertEquals(false, c.dc)
                assertNull(c.source); assertNull(c.meterKwh); assertFalse(c.provisional)
            }
            assertEquals(9, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    /** From version 0.4.0 (schema 8): every trip and charge stays as it is, and no trip carries the new mark. */
    @Test fun anUpdateFrom040KeepsEverything() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("plumen.db")
        val steps = listOf(AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8)
        val helper = FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(ctx).name("plumen.db").callback(object : SupportSQLiteOpenHelper.Callback(8) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                v031.forEach(db::execSQL); steps.forEach { it.migrate(db) }
                db.execSQL("INSERT INTO trips (vehicleId, startTs, endTs, distanceKm, kwh, kwhEstimated, packKwh, reportedStartSoc, reportedEndSoc, reportedWh, byLevel, source, category) " +
                    "VALUES ('car', 9500, 9900, 20.0, 3.5, 1, 46.0, 70, 62, 2100, 1, 'cloud', 'TAX')")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build())
        fun rows(db: SupportSQLiteDatabase, table: String) = db.query("SELECT * FROM $table ORDER BY id").use { c ->
            buildList { while (c.moveToNext()) add(c.columnNames.indices.associate { c.getColumnName(it) to c.getString(it) }) }
        }
        val trips = rows(helper.writableDatabase, "trips"); val charges = rows(helper.writableDatabase, "charges")
        helper.close()
        assertEquals(3, trips.size)
        val db = AppDatabase.create(ctx)
        try {
            val new = db.openHelper.readableDatabase
            assertEquals(trips.map { it + ("reportedOff" to "0") }, rows(new, "trips")); assertEquals(charges, rows(new, "charges"))
            runBlocking { assertTrue(db.trips().all("car").none { it.reportedOff }) }
        } finally {
            db.close()
        }
    }
}
