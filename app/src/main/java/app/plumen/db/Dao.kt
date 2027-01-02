package app.plumen.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId ORDER BY startTs DESC")
    fun observe(vehicleId: String): Flow<List<Trip>>

    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId AND endTs > :since ORDER BY startTs")
    suspend fun since(vehicleId: String, since: Long): List<Trip>

    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId ORDER BY startTs")
    suspend fun all(vehicleId: String): List<Trip>

    @Insert
    suspend fun insert(t: Trip): Long

    @Update
    suspend fun update(t: Trip)

    @Query("SELECT * FROM trips WHERE id IN (:ids) ORDER BY startTs")
    suspend fun byIds(ids: List<Long>): List<Trip>

    @Query("DELETE FROM trips WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE trips SET category = :category WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<Long>, category: TripCategory)
}

@Dao
interface ChargeDao {
    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId ORDER BY startTs DESC")
    fun observe(vehicleId: String): Flow<List<Charge>>

    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId AND kind = 'charge' AND startTs >= :fromTs ORDER BY startTs DESC")
    suspend fun since(vehicleId: String, fromTs: Long): List<Charge>

    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId AND endTs IS NULL ORDER BY startTs DESC LIMIT 1")
    suspend fun running(vehicleId: String): Charge?

    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId ORDER BY startTs DESC LIMIT 1")
    suspend fun latest(vehicleId: String): Charge?

    @Query("SELECT * FROM charges WHERE id = :id")
    suspend fun byId(id: Long): Charge?

    @Insert
    suspend fun insert(c: Charge): Long

    @Update
    suspend fun update(c: Charge)

    /** The newest finished home charge before [beforeTs]. */
    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId AND kind = 'charge' AND endTs IS NOT NULL AND startTs < :beforeTs ORDER BY startTs DESC LIMIT 1")
    suspend fun lastFinished(vehicleId: String, beforeTs: Long): Charge?

    @Query("DELETE FROM charges WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId ORDER BY startTs")
    suspend fun all(vehicleId: String): List<Charge>

    /** Sessions of [vehicleId] that started between [fromTs] and [toTs]. */
    @Query("SELECT * FROM charges WHERE vehicleId = :vehicleId AND kind = 'charge' AND startTs BETWEEN :fromTs AND :toTs")
    suspend fun near(vehicleId: String, fromTs: Long, toTs: Long): List<Charge>
}

@Dao
interface AlertDao {
    @Query("SELECT * FROM alerts WHERE vehicleId = :vehicleId ORDER BY active DESC, since DESC, firstSeen DESC")
    fun observe(vehicleId: String): Flow<List<VehicleAlert>>

    @Query("SELECT * FROM alerts WHERE vehicleId = :vehicleId")
    suspend fun all(vehicleId: String): List<VehicleAlert>

    /** [alerts] is what the car reports now; everything else is over. */
    @Transaction
    suspend fun replace(vehicleId: String, alerts: List<VehicleAlert>) {
        deactivateAll(vehicleId)
        alerts.forEach { upsert(it) }
    }

    @Query("UPDATE alerts SET active = 0 WHERE vehicleId = :vehicleId")
    suspend fun deactivateAll(vehicleId: String)

    @Upsert
    suspend fun upsert(a: VehicleAlert)
}

@Dao
interface KvDao {
    @Query("SELECT value FROM kv WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM kv WHERE substr(`key`, 1, length(:start)) = :start")
    suspend fun startingWith(start: String): List<KeyValue>

    @Query("SELECT value FROM kv WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(kv: KeyValue)

    @Query("DELETE FROM kv WHERE `key` = :key")
    suspend fun delete(key: String)

    /** Entries of [start] whose key comes before [end]. */
    @Query("DELETE FROM kv WHERE substr(`key`, 1, length(:start)) = :start AND `key` < :end")
    suspend fun deleteBefore(start: String, end: String)

    @Query("DELETE FROM kv WHERE substr(`key`, 1, length(:start)) = :start")
    suspend fun deleteAll(start: String)

    /** How much text lies under [start], and its first key. */
    @Query("SELECT COALESCE(SUM(length(`key`) + length(value)), 0) AS bytes, MIN(`key`) AS first FROM kv WHERE substr(`key`, 1, length(:start)) = :start")
    suspend fun stored(start: String): KvStored
}

data class KvStored(val bytes: Long, val first: String?)

/** Whole-table access for backup and restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM trips ORDER BY startTs") suspend fun trips(): List<Trip>
    @Query("SELECT * FROM charges ORDER BY startTs") suspend fun charges(): List<Charge>
    @Query("SELECT * FROM kv") suspend fun kv(): List<KeyValue>
    @Query("DELETE FROM trips") suspend fun clearTrips()
    @Query("DELETE FROM charges") suspend fun clearCharges()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTrips(t: List<Trip>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCharges(c: List<Charge>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putKv(k: List<KeyValue>)
}
