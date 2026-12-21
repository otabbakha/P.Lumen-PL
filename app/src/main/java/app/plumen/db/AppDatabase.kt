package app.plumen.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter fun fromCategory(c: TripCategory): String = c.name
    @TypeConverter fun toCategory(s: String): TripCategory = runCatching { TripCategory.valueOf(s) }.getOrDefault(TripCategory.PRIVATE)
}

@Database(entities = [Trip::class, Charge::class, VehicleAlert::class, KeyValue::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trips(): TripDao
    abstract fun charges(): ChargeDao
    abstract fun alerts(): AlertDao
    abstract fun kv(): KvDao
    abstract fun backup(): BackupDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "plumen.db").build()
    }
}
