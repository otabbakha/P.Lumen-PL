package app.plumen.domain

import androidx.annotation.StringRes
import app.plumen.R
import kotlinx.serialization.Serializable

enum class Powertrain { ELECTRIC, PLUGIN_HYBRID, COMBUSTION }

enum class CarState(@StringRes val text: Int) {
    CHARGING(R.string.state_charging), DRIVING(R.string.state_driving), IGNITION_ON(R.string.state_ignition),
    PLUGGED(R.string.state_plugged), PARKED(R.string.state_parked),
}

/** One cleaned-up reading of /vehicles/{id}/status with all known corrections applied. */
@Serializable
data class VehicleStatus(
    val fetchedAt: Long,
    val updatedAt: Long? = null,
    val powertrain: Powertrain = Powertrain.ELECTRIC,
    val soc: Double? = null,
    /** [soc] is the one before: the car reported another that cannot be true, see [LevelDoubt]. */
    val levelHeld: Boolean = false,
    val rangeElectricKm: Double? = null,
    val fuelLevel: Double? = null,
    val rangeFuelKm: Double? = null,
    val odometerKm: Double? = null,
    val odometerAt: Long? = null,
    val moving: Boolean = false,
    val movingAt: Long? = null,
    val ignition: String = "",
    /** The ignition was on in a report that was fresh when it was read; the car drives or stands. */
    val ignitionOn: Boolean = false,
    /** Time of the car's latest report, whatever it was about. */
    val reportedAt: Long? = null,
    val charging: Boolean = false,
    /** What the car says. For what is shown and recorded see [cable]. */
    val plugged: Boolean = false,
    /** This car often says "plugged in" without a cable, see [CableTrust]. */
    val cableDoubt: Boolean = false,
    val chargingMode: String? = null,
    /** Range gained per hour while charging, as reported (km/h). */
    val chargingRate: Double? = null,
    /** As reported; 0 says nothing below 100 %. What it counts to: see [chargeTo]. */
    val remainingChargeSec: Long? = null,
    /** Level (%) the remaining time counts to, as the last readings show ([ChargeTimes]); null while that is not known. */
    val chargeTo: Int? = null,
    /** Percent per hour in the last readings of this charge; null while too short. */
    val chargeSpeed: Double? = null,
    /** The car ended the charge by itself, maybe at its own limit. */
    val chargeFinished: Boolean = false,
    val nextDelayedTime: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    /** When the car reported its position; null when it did not say. */
    val positionAt: Long? = null,
    /** Direction the car faced at its last position, in degrees clockwise from north. */
    val heading: Double? = null,
    val outsideTemp: Double? = null,
    val soh: Double? = null,
    /** [soh] is the health by the battery's resistance, not by its capacity. */
    val sohByResistance: Boolean = false,
    val energyNowKwh: Double? = null,
    val energyCapacityKwh: Double? = null,
    /** When the energy and level of the battery were measured; may be older than [updatedAt]. */
    val energyAt: Long? = null,
    val kwhCorrected: Boolean = false,
    /** State of charge of the 12 V battery in % (the API calls it "voltage"); see [volts12v]. */
    val battery12v: Double? = null,
    val preconditioning: Boolean = false,
    /** What the car gives as the reason why the climate control did not start, in its own word, and when it said so. */
    val climateFail: String? = null,
    val climateAt: Long? = null,
    /** The car keeps its location to itself, by its own privacy setting. */
    val locationOff: Boolean = false,
    /** Preconditioning programs in the shape the ThermalPrecond command expects (JSON). */
    val programsJson: String? = null,
    val adBlueKm: Double? = null,
    /** Doors locked as reported; null when the vehicle does not report a lock state (no remote locking). */
    val doorsLocked: Boolean? = null,
) {
    /** Plugged in, as far as the car can be believed. */
    val cable: Boolean get() = plugged && !cableDoubt

    /** [cable], or it charges. */
    val connected: Boolean get() = cable || charging

    /** On the road: drives, or stands with the ignition on, e.g. at a light. */
    val inUse: Boolean get() = moving || ignitionOn

    /** [battery12v] is in volts and not in %, as some cars are said to send it: a car whose 12 V battery is at 16 % would not report any more. */
    val volts12v: Boolean get() = battery12v?.let { it in 6.0..16.0 } == true

    /** The 12 V battery is about half empty (12.2 V at rest are 50 %); a lead battery should not be drained further. False when the car does not tell. */
    val low12v: Boolean get() = battery12v?.let { it > 0 && it < if (volts12v) LOW_12V_VOLTS else LOW_12V_PCT } == true

    /**
     * How old the battery level really is. While it charges, a car may send a new report with the
     * level of the one before. A much older time is not trusted: some cars never renew it.
     */
    val levelAt: Long? get() = energyAt?.takeIf { e -> charging && updatedAt != null && updatedAt - e in 600..3600 } ?: updatedAt

    /** What the car does, the same everywhere in the app. A report from the road that is no longer fresh says nothing. */
    fun state(now: Long = System.currentTimeMillis() / 1000): CarState {
        val fresh = now - (listOfNotNull(reportedAt, movingAt).maxOrNull() ?: updatedAt ?: fetchedAt) < FRESH
        return when {
            charging -> CarState.CHARGING
            moving && fresh -> CarState.DRIVING
            cable -> CarState.PLUGGED
            ignitionOn && fresh -> CarState.IGNITION_ON
            else -> CarState.PARKED
        }
    }

    val rangeTotalKm: Double?
        get() = when (powertrain) {
            Powertrain.ELECTRIC -> rangeElectricKm
            Powertrain.COMBUSTION -> rangeFuelKm
            Powertrain.PLUGIN_HYBRID -> listOfNotNull(rangeElectricKm, rangeFuelKm).takeIf { it.isNotEmpty() }?.sum()
        }

    /** "AC" or "DC" while the car says how it charges; its raw value ("No", "Slow", "Quick") is never shown. */
    val chargingType: String? get() = when {
        dcCharging -> "DC"
        chargingMode.equals("Slow", ignoreCase = true) -> "AC"
        else -> null
    }

    /** DC fast charging: the car reports the charging mode "Quick" (AC is "Slow"). No value counts as AC. */
    val dcCharging: Boolean get() = chargingMode.equals("Quick", ignoreCase = true)

    /**
     * When the charge under way reaches [target] %, or the level where the car stops by itself if that is lower. From
     * the remaining time of the car; without one, from the speed of the last readings. Null when neither is known,
     * when the level is there already, and never a time that has passed.
     */
    fun reachAt(target: Int, now: Long = System.currentTimeMillis() / 1000): ChargeAt? {
        val s = soc?.takeIf { charging } ?: return null
        val end = chargeTo ?: 100
        val level = minOf(target, end)
        if (s >= level) return null
        val left = remainingChargeSec?.takeIf { it > 0 }
        val sec = when {
            left != null -> left * (level - s) / (end - s)
            // At a fast charger the last part is much slower than the readings so far.
            chargeSpeed != null && (!dcCharging || level <= ChargeTimes.CARE) -> (level - s) / chargeSpeed * 3600
            else -> return null
        }
        val at = (updatedAt ?: fetchedAt) + sec.toLong()
        return if (at <= now) null else ChargeAt(level, at, about = left == null || chargeTo == null || dcCharging && level < end)
    }

    /** The times to show: when the charge [limit] is reached (0 = none), and when the car stops. Only one when both are the same. */
    fun chargeTimes(limit: Int, now: Long = System.currentTimeMillis() / 1000): List<ChargeAt> =
        listOfNotNull(if (limit > 0) reachAt(limit, now) else null, reachAt(100, now)).distinctBy { it.level }

    companion object {
        /** Seconds for which a report from the road says what the car does now. */
        const val FRESH = 900L
        const val LOW_12V_PCT = 50.0
        const val LOW_12V_VOLTS = 12.2
    }
}
