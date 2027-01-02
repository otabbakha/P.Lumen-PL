package app.plumen.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class TripCategory { PRIVATE, TAX, BUSINESS }

@Serializable
@Entity(tableName = "trips", indices = [Index("startTs"), Index("vehicleId")])
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val startTs: Long,
    val endTs: Long,
    val distanceKm: Double,
    val startOdo: Double? = null,
    val endOdo: Double? = null,
    /** Electric energy used (kWh, corrected). */
    val kwh: Double? = null,
    /** Fuel used (litres). */
    val fuelL: Double? = null,
    val avgSpeed: Double? = null,
    val startSoc: Double? = null,
    val endSoc: Double? = null,
    val startLat: Double? = null,
    val startLon: Double? = null,
    val endLat: Double? = null,
    val endLon: Double? = null,
    val startAlt: Double? = null,
    val endAlt: Double? = null,
    val temp: Double? = null,
    /**
     * "cloud" (trip history) or "live" (detected by another trip log from the battery level and
     * mileage). TripMerge also sets "live" when it fills [kwh] from such a log; SocLog then
     * leaves that value alone, only a measured one from the trip history replaces it.
     * "file": an older trip from the CSV file of the brand's app (see TripFile).
     */
    val source: String = "cloud",
    val category: TripCategory = TripCategory.PRIVATE,
    /** [kwh] was calculated from the battery level, not reported by the trip history. */
    val kwhEstimated: Boolean = false,
    /** The user typed in the battery levels (see ManualSoc): start time of the first trip they were entered for, the same for all of them. */
    val socEntry: Long? = null,
    /** Battery size (kWh) an older [kwh] was worked out with again later; null for all others (see TripRecalc). */
    val packKwh: Double? = null,
    /** Trips from a file have no positions, only addresses. They are never looked up. */
    val startAddress: String? = null,
    val endAddress: String? = null,
    /** The file this trip came with: when it was added (seconds). */
    val fileId: Long? = null,
    /** What the trip history itself says, whatever [kwh] is: battery level (%) at start and end, and the electric energy (Wh, not corrected). */
    val reportedStartSoc: Double? = null,
    val reportedEndSoc: Double? = null,
    val reportedWh: Double? = null,
    /** The reported energy does not fit the battery level: [kwh] comes from the level and [packKwh] (see LevelUse). None when the drop is too small. */
    val byLevel: Boolean = false,
    /** The reported energy is far from what the battery lost on this trip: [kwh] comes from the battery, [reportedWh] stays (see TripProof). */
    val reportedOff: Boolean = false,
) {
    /** For sums and averages: also the small energy that a trip on its own does not show. */
    val sumKwh: Double? get() = kwh ?: app.plumen.domain.LevelUse.tiny(this)
    val durationSec get() = (endTs - startTs).coerceAtLeast(0)
    val kwhPer100: Double? get() = kwh?.takeIf { distanceKm > 0 }?.let { it / distanceKm * 100 }
    val altDiff: Double? get() = if (startAlt != null && endAlt != null) endAlt - startAlt else null
}

@Serializable
@Entity(tableName = "charges", indices = [Index("startTs"), Index("vehicleId")])
data class Charge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val startTs: Long,
    val endTs: Long? = null,
    val socStart: Double? = null,
    val socEnd: Double? = null,
    val odometerKm: Double? = null,
    /** The energy that costs are calculated from (kWh): [meterKwh] once known, otherwise what went into the battery. */
    val kwh: Double? = null,
    /** Price per kWh used for this session (€/kWh). */
    val pricePerKwh: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** "charge" or "refuel". */
    val kind: String = "charge",
    /** DC fast charging (true), AC (false) or not known (null); detected from the car, changeable by the user. */
    val dc: Boolean? = null,
    /** The user typed [pricePerKwh] in: never recalculated or overwritten by the app or evcc. */
    @ColumnInfo(defaultValue = "0")
    val priceManual: Boolean = false,
    /** When energy went in, inside the time on the cable ([startTs] to [endTs]); null = not known. */
    val chargeStartTs: Long? = null,
    val chargeEndTs: Long? = null,
    /** Measured by the wallbox (evcc): energy and average price. */
    val meterKwh: Double? = null,
    val meterPrice: Double? = null,
    /** Energy in the battery, always an estimate. */
    val batteryKwh: Double? = null,
    /** Where [kwh] comes from (ChargeCalc.LEVEL or EVCC); null for charges of older app versions, which stay as they are. */
    val source: String? = null,
    /** At Home with evcc, but its session is not there yet. */
    @ColumnInfo(defaultValue = "0")
    val provisional: Boolean = false,
    /** Energy by price, "kWh:price;…" (ChargeCalc.Part). */
    val priceParts: String? = null,
) {
    val cost: Double? get() = if (kwh != null && pricePerKwh != null) kwh * pricePerKwh else null
    val running get() = endTs == null
}

@Entity(tableName = "alerts")
data class VehicleAlert(
    @PrimaryKey val key: String,
    val vehicleId: String,
    val text: String,
    val type: String,
    val active: Boolean,
    val since: Long?,
    val firstSeen: Long,
)

/** Small key/value store for cached API data (last status, maintenance, raw responses, pictures…). */
@Serializable
@Entity(tableName = "kv")
data class KeyValue(@PrimaryKey val key: String, val value: String, val updatedAt: Long)
