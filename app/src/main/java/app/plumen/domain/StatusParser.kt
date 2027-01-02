package app.plumen.domain

import app.plumen.core.arr
import app.plumen.core.bool
import app.plumen.core.el
import app.plumen.core.firstWith
import app.plumen.core.isoDurationSeconds
import app.plumen.core.isoToEpoch
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.path
import app.plumen.core.str
import app.plumen.data.KwhCorrection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Turns the raw status response into a [VehicleStatus].
 *
 * Corrections that are required for correct values (all verified on an e-2008):
 *  - kWh values are reported too small on some vehicles; factor 1.343 (HA integration issue #272).
 *  - SoH: `health.capacity`, else `health.resistance`, see [health].
 *  - "moving" only counts as in [driving].
 *  - `battery.voltage` is the 12 V battery state of charge in %, not volts.
 */
object StatusParser {
    const val KWH_FACTOR = 1.343

    /** [prev]: the reading before of the same car, to see whether it got on. */
    fun parse(j: JsonElement, now: Long, correction: KwhCorrection, nominalKwh: Double?, prev: VehicleStatus? = null): VehicleStatus {
        val energies = energies(j)
        val el = energies.firstWith("type", "Electric")
        val fuel = energies.firstWith("type", "Fuel")
        val powertrain = when {
            el != null && fuel != null -> Powertrain.PLUGIN_HYBRID
            fuel != null -> Powertrain.COMBUSTION
            else -> Powertrain.ELECTRIC
        }
        val ch = el.path("extension.electric.charging")
        val battery = el.path("extension.electric.battery")
        val kinetic = j.obj("kinetic")
        val ignition = j.obj("ignition").str("type").orEmpty()
        val kinAt = isoToEpoch(kinetic.str("createdAt"))
        val updatedAt = isoToEpoch(el.str("updatedAt")) ?: isoToEpoch(j.str("updatedAt"))
        val connected = ch.bool("plugged") == true && prev?.cableDoubt != true || ch.str("status") == "InProgress"
        val coords = j.obj("lastPosition").obj("geometry").arr("coordinates")
        fun coord(i: Int) = (coords?.getOrNull(i) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        val odometer = j.obj("odometer").num("mileage")
        val reportedAt = listOfNotNull(updatedAt, isoToEpoch(j.obj("ignition").str("createdAt"))).maxOrNull()
        val moving = driving(kinetic.bool("moving"), kinAt, ignition, reportedAt, connected, ch.str("status") == "InProgress", wentOn(prev, reportedAt, odometer, coord(1), coord(0)), now)
        val ac = j.obj("preconditioning").obj("airConditioning")

        val capRaw = battery.obj("load").num("capacity")?.div(1000)
        val corrected = correctionOn(correction, capRaw, nominalKwh)
        fun kwh(key: String): Double? {
            val v = battery.obj("load").num(key) ?: return null
            if (v < 1) return null
            return v / 1000 * (if (corrected) KWH_FACTOR else 1.0)
        }

        return VehicleStatus(
            fetchedAt = now,
            updatedAt = updatedAt,
            powertrain = powertrain,
            soc = el.num("level"),
            rangeElectricKm = el.num("autonomy"),
            fuelLevel = fuel.num("level"),
            rangeFuelKm = fuel.num("autonomy"),
            odometerKm = odometer,
            odometerAt = isoToEpoch(j.obj("odometer").str("createdAt")),
            moving = moving,
            movingAt = kinAt,
            ignition = ignition,
            ignitionOn = ignition == "StartUp" && !connected && reportedAt != null && now - reportedAt < VehicleStatus.FRESH,
            reportedAt = reportedAt,
            charging = ch.str("status") == "InProgress",
            plugged = ch.bool("plugged") == true,
            chargingMode = ch.str("chargingMode"),
            chargingRate = ch.num("chargingRate"),
            remainingChargeSec = isoDurationSeconds(ch.str("remainingTime")),
            chargeFinished = ch.str("status").equals("Finished", ignoreCase = true),
            nextDelayedTime = ch.str("nextDelayedTime"),
            latitude = coord(1),
            longitude = coord(0),
            altitude = coord(2),
            positionAt = j.obj("lastPosition").let { p -> listOf(p.obj("properties"), p).firstNotNullOfOrNull { isoToEpoch(it.str("updatedAt") ?: it.str("createdAt")) } },
            heading = j.obj("lastPosition").obj("properties").num("heading")?.takeIf { it in 0.0..360.0 },
            outsideTemp = j.obj("environment").obj("air").num("temp"),
            soh = health(battery)?.first,
            sohByResistance = health(battery)?.second == true,
            energyNowKwh = kwh("residual"),
            energyCapacityKwh = kwh("capacity"),
            energyAt = batteryLoad(j)?.at,
            kwhCorrected = corrected,
            battery12v = j.obj("battery").num("voltage"),
            preconditioning = ac.str("status") in setOf("Enabled", "Running", "On"),
            climateFail = ac.str("failureCause"), climateAt = isoToEpoch(ac.str("updatedAt")) ?: isoToEpoch(ac.str("createdAt")),
            locationOff = j.obj("privacy").str("state") in setOf("Geolocation", "Full"),
            // A missing list says nothing: what is known stays, or it would look (and be sent back) as four empty slots.
            programsJson = if (ac.arr("programs") != null) programs(ac).toString() else prev?.programsJson,
            adBlueKm = findAdBlue(j),
            doorsLocked = doorsLocked(j),
        )
    }

    /**
     * Drives: the car says that it moves, or its ignition is on and it is clearly somewhere else than
     * in its report before ([wentOn]). Some cars send no "kinetic" at all while they drive; ignition
     * on alone can also be a standing car, so it only counts as [VehicleStatus.ignitionOn].
     * A reading older than [VehicleStatus.FRESH] says nothing, and neither does one of a car that
     * charges. With the cable in, only a fresh [moving] counts: the cable state can lag behind. [moving]: null when the car did not say. [reportedAt]: the latest report of the car.
     */
    fun driving(moving: Boolean?, movingAt: Long?, ignition: String, reportedAt: Long?, connected: Boolean, charging: Boolean, wentOn: Boolean, now: Long): Boolean {
        if (charging || ignition == "Stop") return false
        fun fresh(t: Long?) = t != null && now - t < VehicleStatus.FRESH
        if (connected) return moving == true && fresh(movingAt)
        val started = ignition == "StartUp" && fresh(reportedAt)
        return when (moving) {
            true -> movingAt == null || fresh(movingAt) || started
            false -> false
            null -> started && wentOn
        }
    }

    /**
     * Whether the car got on since its report before, at most [VehicleStatus.FRESH] earlier: by mileage
     * or by place (more than the position jumps while standing). The same report again says the same.
     */
    fun wentOn(prev: VehicleStatus?, reportedAt: Long?, odometerKm: Double?, latitude: Double?, longitude: Double?): Boolean {
        val before = prev?.reportedAt ?: return false
        val passed = (reportedAt ?: return false) - before
        if (passed == 0L) return prev.moving
        if (passed !in 1..VehicleStatus.FRESH) return false
        val km = if (odometerKm != null && prev.odometerKm != null) odometerKm - prev.odometerKm else 0.0
        val m = if (latitude != null && longitude != null && prev.latitude != null && prev.longitude != null)
            MyPlaces.distanceM(prev.latitude, prev.longitude, latitude, longitude) else 0.0
        return km > 0.2 || m > 200
    }

    /** Newer answers have "energies", older ones "energy"; an empty list says nothing. */
    private fun energies(j: JsonElement): JsonArray = j.arr("energies")?.takeIf { it.isNotEmpty() } ?: j.arr("energy") ?: JsonArray(emptyList())

    /** Which fields the answer has below "energies" and "energy", with no values but the type: to see why there is no battery level. */
    fun energyFields(j: JsonElement?): String = listOf("energies", "energy").joinToString(" · ") { name ->
        fun names(e: JsonElement): String = when (e) {
            is JsonObject -> e.entries.joinToString(", ", "{", "}") { (k, v) -> if (k == "type") "type=${(v as? JsonPrimitive)?.contentOrNull}" else if (v is JsonObject || v is JsonArray) k + names(v) else k }
            is JsonArray -> e.joinToString(", ", "[", "]", transform = ::names)
            else -> ""
        }
        name + ": " + (j.el(name)?.let(::names) ?: "missing")
    }

    /** What the car said about its cable, exactly as reported. */
    fun cable(j: JsonElement): CableTrust.Said {
        val el = energies(j).firstWith("type", "Electric")
        val ch = el.path("extension.electric.charging")
        return CableTrust.Said(ch.bool("plugged"), ch.str("status"), isoToEpoch(el.str("updatedAt")))
    }

    /** The part of the answer about the drive battery. */
    fun battery(j: JsonElement): JsonElement? =
        energies(j).firstWith("type", "Electric").path("extension.electric.battery")

    /** The energy values of the battery exactly as reported; null when there are none. */
    fun batteryLoad(j: JsonElement): BatteryLoad? {
        val battery = battery(j)
        val load = battery.obj("load")
        val r = BatteryLoad(load.num("residual"), load.num("capacity"), battery.obj("health").num("capacity"), isoToEpoch(load.str("createdAt") ?: load.str("updatedAt")))
        return r.takeIf { it.residualWh != null || it.capacityWh != null || it.healthPct != null }
    }

    /**
     * The factor for the energy of trips. A status without the capacity (the car does not send it
     * every time) says nothing in automatic mode, so then the [remembered] result of the last
     * status that had it counts.
     */
    fun tripFactor(mode: KwhCorrection, remembered: Boolean?): Double = when (mode) {
        KwhCorrection.ON -> KWH_FACTOR
        KwhCorrection.OFF -> 1.0
        KwhCorrection.AUTOMATIC -> if (remembered == true) KWH_FACTOR else 1.0
    }

    /** Automatic: correct when the raw capacity is clearly below the pack size and the corrected value fits. */
    fun correctionOn(mode: KwhCorrection, capRawKwh: Double?, nominalKwh: Double?): Boolean = when (mode) {
        KwhCorrection.ON -> true
        KwhCorrection.OFF -> false
        KwhCorrection.AUTOMATIC -> when {
            capRawKwh == null -> false
            nominalKwh != null && nominalKwh > 0 -> capRawKwh < nominalKwh * 0.85 && capRawKwh * KWH_FACTOR <= nominalKwh * 1.15
            // Without a configured pack size: the known affected models report ~33.5 kWh for a ~45 kWh pack.
            else -> capRawKwh in 30.0..40.0
        }
    }

    /**
     * State of health in %, and whether it is the one by resistance. The interface has two: by capacity
     * and by resistance, both in %. Some cars send only the second one (e-2008), others a 0 for it.
     */
    fun health(battery: JsonElement?): Pair<Double, Boolean>? {
        val h = battery.obj("health")
        fun value(name: String) = h.num(name)?.takeIf { it in BatteryHealth.VALID }
        return value("capacity")?.let { it to false } ?: value("resistance")?.let { it to true }
    }

    /** Programs in command shape; empty slots must be sent too, otherwise the car deletes them. */
    fun programs(ac: JsonObject?): JsonObject {
        val slots = (1..4).associateWith { Triple(IntArray(7), Pair(34, 7), 0) }.toMutableMap()
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        (ac.arr("programs") ?: JsonArray(emptyList())).forEach { p ->
            val slot = p.num("slot")?.toInt() ?: return@forEach
            val dayList = (p.obj("occurence").el("day") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: return@forEach
            val m = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?""").find(p.str("start").orEmpty()) ?: return@forEach
            if (slot !in 1..4) return@forEach
            slots[slot] = Triple(
                IntArray(7) { if (days[it] in dayList) 1 else 0 },
                Pair(m.groupValues[1].toIntOrNull() ?: 0, m.groupValues[2].toIntOrNull() ?: 0),
                if (p.bool("enabled") == true) 1 else 0,
            )
        }
        return buildJsonObject {
            slots.toSortedMap().forEach { (i, s) ->
                putJsonObject("program$i") {
                    putJsonArray("day") { s.first.forEach { add(JsonPrimitive(it)) } }
                    put("hour", s.second.first)
                    put("minute", s.second.second)
                    put("on", s.third)
                }
            }
        }
    }

    /** Lock state from doorsState.lockedState(s); null when the vehicle reports none. */
    fun doorsLocked(j: JsonElement?): Boolean? {
        val d = j.obj("doorsState")
        val list = (d.arr("lockedStates") ?: d.arr("lockedState"))?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: return null
        if (list.isEmpty()) return null
        return list.any { it == "Locked" || it == "SuperLocked" }
    }

    /** Whether the answer names the programs at all; [programs] cannot tell a missing list from four empty slots. */
    fun hasPrograms(raw: JsonElement?): Boolean =
        raw.obj("preconditioning").obj("airConditioning").arr("programs") != null

    /** Number of active preconditioning programs (for display). */
    fun activePrograms(programsJson: String?): Int =
        Regex(""""on"\s*:\s*1""").findAll(programsJson.orEmpty()).count()

    private fun findAdBlue(j: JsonElement?): Double? {
        fun walk(e: JsonElement?): Double? = when (e) {
            is JsonObject -> e.entries.firstNotNullOfOrNull { (k, v) ->
                if (k.contains("adblue", ignoreCase = true)) (v as? JsonObject)?.num("autonomy") ?: (v as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                else walk(v)
            }
            is JsonArray -> e.firstNotNullOfOrNull { walk(it) }
            else -> null
        }
        return walk(j)
    }
}
