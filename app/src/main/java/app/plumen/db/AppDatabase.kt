package app.plumen.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter fun fromCategory(c: TripCategory): String = c.name
    @TypeConverter fun toCategory(s: String): TripCategory = runCatching { TripCategory.valueOf(s) }.getOrDefault(TripCategory.PRIVATE)
}

@Database(entities = [Trip::class, Charge::class, VehicleAlert::class, KeyValue::class], version = 9, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trips(): TripDao
    abstract fun charges(): ChargeDao
    abstract fun alerts(): AlertDao
    abstract fun kv(): KvDao
    abstract fun backup(): BackupDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "plumen.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()

        /** Charges: AC/DC and a price the user typed in. Existing charges keep everything; AC/DC stays unknown. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE charges ADD COLUMN dc INTEGER")
                db.execSQL("ALTER TABLE charges ADD COLUMN priceManual INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Trips: energy calculated from the battery level is marked, so a measured value can replace it. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN kwhEstimated INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Trips: battery levels typed in by the user are marked, so the app does not recalculate them. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN socEntry INTEGER")
            }
        }

        /** Charges: charging time, wallbox and battery energy, source and price shares. Existing charges keep their values. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("chargeStartTs INTEGER", "chargeEndTs INTEGER", "meterKwh REAL", "meterPrice REAL", "batteryKwh REAL", "source TEXT",
                    "provisional INTEGER NOT NULL DEFAULT 0", "priceParts TEXT").forEach { db.execSQL("ALTER TABLE charges ADD COLUMN $it") }
            }
        }

        /** Trips: the battery size of an energy value that was worked out again. Existing trips keep everything. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN packKwh REAL")
            }
        }

        /** Trips: addresses and mark of those that came from a file. Existing trips keep everything. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("startAddress TEXT", "endAddress TEXT", "fileId INTEGER").forEach { db.execSQL("ALTER TABLE trips ADD COLUMN $it") }
            }
        }

        /** Trips: what the history itself reports, and the mark of those worked out from the battery level. Existing trips keep everything. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("reportedStartSoc REAL", "reportedEndSoc REAL", "reportedWh REAL", "byLevel INTEGER NOT NULL DEFAULT 0").forEach { db.execSQL("ALTER TABLE trips ADD COLUMN $it") }
            }
        }

        /** Trips: the mark of those whose reported energy was far from what the battery lost. Existing trips keep everything. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN reportedOff INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
