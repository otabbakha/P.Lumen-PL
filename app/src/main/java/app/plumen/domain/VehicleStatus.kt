package app.plumen.domain

import kotlinx.serialization.Serializable

enum class Powertrain { ELECTRIC, PLUGIN_HYBRID, COMBUSTION }

/** One cleaned-up reading of /vehicles/{id}/status with all known corrections applied. */
@Serializable
data class VehicleStatus(
    val fetchedAt: Long,
    val updatedAt: Long? = null,
    val powertrain: Powertrain = Powertrain.ELECTRIC,
    val soc: Double? = null,
    val rangeElectricKm: Double? = null,
    val fuelLevel: Double? = null,
    val rangeFuelKm: Double? = null,
    val odometerKm: Double? = null,
    val odometerAt: Long? = null,
    val moving: Boolean = false,
    val movingAt: Long? = null,
    val ignition: String = "",
    val charging: Boolean = false,
    val plugged: Boolean = false,
    val chargingMode: String? = null,
    /** Range gained per hour while charging, as reported (km/h). */
    val chargingRate: Double? = null,
    val remainingChargeSec: Long? = null,
    val nextDelayedTime: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val outsideTemp: Double? = null,
    val soh: Double? = null,
    val energyNowKwh: Double? = null,
    val energyCapacityKwh: Double? = null,
    val kwhCorrected: Boolean = false,
    /** State of charge of the 12 V battery in % (the API calls it "voltage"). */
    val battery12v: Double? = null,
    val preconditioning: Boolean = false,
    /** Preconditioning programs in the shape the ThermalPrecond command expects (JSON). */
    val programsJson: String? = null,
    val adBlueKm: Double? = null,
    /** Doors locked as reported; null when the vehicle does not report a lock state (no remote locking). */
    val doorsLocked: Boolean? = null,
) {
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

    /** Epoch seconds when charging to 100 % is expected to finish. */
    val chargeDoneAt: Long?
        get() = remainingChargeSec?.let { (updatedAt ?: fetchedAt) + it }

    /** Linear estimate of when [target] % is reached, from the remaining time to 100 %. */
    fun reachAt(target: Int): Long? {
        val s = soc ?: return null
        val rem = remainingChargeSec ?: return null
        if (s >= target) return null
        if (s >= 100) return null
        return (updatedAt ?: fetchedAt) + (rem * (target - s) / (100 - s)).toLong()
    }
}
