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

@Database(entities = [Trip::class, Charge::class, VehicleAlert::class, KeyValue::class], version = 2, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trips(): TripDao
    abstract fun charges(): ChargeDao
    abstract fun alerts(): AlertDao
    abstract fun kv(): KvDao
    abstract fun backup(): BackupDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "plumen.db").addMigrations(MIGRATION_1_2).build()

        /** Charges: AC/DC and a price the user typed in. Existing charges keep everything; AC/DC stays unknown. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE charges ADD COLUMN dc INTEGER")
                db.execSQL("ALTER TABLE charges ADD COLUMN priceManual INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
