package app.plumen.domain

import androidx.annotation.StringRes
import app.plumen.R
import app.plumen.core.arr
import app.plumen.core.bool
import app.plumen.core.isoToEpoch
import app.plumen.core.num
import app.plumen.core.obj
import app.plumen.core.str
import app.plumen.db.VehicleAlert
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The car's own alerts, from the answer of "vehicles/{id}/alerts". */
object CarAlerts {
    /** An alert that is over is still told and shown for a day: the car may only have raised it for a minute. */
    const val RECENT = 86_400L

    /** [alerts] as they are now; [news]: those to notify about. */
    data class Update(val alerts: List<VehicleAlert>, val news: List<VehicleAlert>)

    /** The answer has no list of alerts and does not say that there are none; the known ones then stay as they are. */
    class NoList : Exception()

    /** An answer without any alert. */
    val NONE = JsonArray(emptyList())

    /** By the API's documentation this number says: no data in this context. Any other 404 stays an error. */
    fun isNone(e: app.plumen.api.ApiException): Boolean = e.code == 404 && e.reply == "40499"

    /**
     * Whether an empty list says nothing about the car: the last request failed ([failed]: its reason),
     * or there was no data ([note]) and the cloud does not offer alerts for this car ([offered] = "no").
     */
    fun unread(failed: String?, note: String?, offered: String?): Boolean = !failed.isNullOrEmpty() || !note.isNullOrEmpty() && offered == "no"

    /**
     * How long to wait (s) before asking again. A day after 404 for a car that never [had] a list, unless the
     * cloud offers alerts for it and only had none so far ([note]): the first one must not come a day late.
     */
    fun wait(failed: String?, note: String?, offered: String?, had: Boolean): Long {
        val nothing = Regex("HTTP 404\\b").containsMatchIn(failed.orEmpty()) || !note.isNullOrEmpty() && offered == "no"
        return if (nothing && !had) DAY_SEC else 0
    }
    private const val DAY_SEC = 86400L

    /** Compares the answer [j] with the alerts [known] so far. The shape for every model is not known, so this reads it defensively. */
    fun update(j: JsonElement, vehicleId: String, known: List<VehicleAlert>, now: Long): Update {
        val before = known.associateBy { it.key }
        val news = mutableListOf<VehicleAlert>()
        val answer = j.obj("_embedded").arr("alerts") ?: j as? JsonArray ?: if (j.num("total") == 0.0) JsonArray(emptyList()) else throw NoList()
        val list = answer.mapNotNull { x ->
            val o = x as? JsonObject ?: return@mapNotNull null
            val type = o.str("type").orEmpty()
            val text = (o.str("message") ?: o.str("label") ?: o.str("description") ?: type.ifEmpty { "Alert" }).take(140)
            val key = vehicleId + ":" + (o.str("id") ?: type.ifEmpty { text }).take(60)
            val old = before[key]
            val since = isoToEpoch(o.str("startedAt") ?: o.str("createdAt"))
            val active = o.bool("active") ?: (o.str("endAt") == null)
            VehicleAlert(key, vehicleId, text, type, active, since, old?.firstSeen ?: now)
        }
            // The same key more than once: the car had it again. The active or latest one counts.
            .groupBy { it.key }.map { (_, l) -> l.maxWith(compareBy({ it.active }, { it.since ?: 0 })) }
        for (a in list) {
            val old = before[a.key]
            val again = old != null && (a.active && !old.active || (a.since ?: 0) > (old.since ?: 0) + 60)
            if ((old == null || again) && recent(a, now)) news += a
        }
        return Update(list, news)
    }

    /** Active, or raised within the last day. */
    fun recent(a: VehicleAlert, now: Long): Boolean = a.active || a.since != null && now - a.since < RECENT

    /** The name in the app's language; null for a type the app does not know (then [plain]). */
    @StringRes
    fun name(type: String): Int? = when (type) {
        "alertOilPressure" -> R.string.al_oil
        "alertCoolantTemp" -> R.string.al_coolant_temp
        "chargingSystemFault" -> R.string.al_charging
        "alertBrakeFluid" -> R.string.al_brake_fluid
        "steeringFault", "powerSteeringFault" -> R.string.al_steering
        "alertCoolantLevel" -> R.string.al_coolant_level
        "laneDepartureWarningSystemFault", "laneDepartureFault" -> R.string.al_lane
        "frontLeftDoorOpen", "frontLeftDoorOpenHighSpeed" -> R.string.al_door_fl
        "frontRightDoorOpen", "frontRightDoorOpenHighSpeed" -> R.string.al_door_fr
        "rearLeftDoorOpen", "rearLeftDoorOpenHighSpeed" -> R.string.al_door_rl
        "rearRightDoorOpen", "rearRightDoorOpenHighSpeed" -> R.string.al_door_rr
        "trunkOpen", "bootOpen", "trunkOpenHighSpeed" -> R.string.al_trunk
        "trunkWindowOpen", "rearScreenOpen" -> R.string.al_rear_window
        "espFault" -> R.string.al_esp
        "batteryLevelFault" -> R.string.al_battery
        "waterInGasoil" -> R.string.al_water_diesel
        "padWearFault" -> R.string.al_brake_pads
        "fuelLevelAlarm" -> R.string.al_fuel
        "airbagOrSeatbeltFault" -> R.string.al_airbag
        "engineFault" -> R.string.al_engine
        "absFault" -> R.string.al_abs
        "riskOfParticleFilterBlockage" -> R.string.al_filter
        "particleFilterAdditiveTooLow" -> R.string.al_filter_add
        "suspensionFault" -> R.string.al_suspension
        "suspensionFaultLimitTo90km" -> R.string.al_suspension_90
        "preaheatingDeactivatedBatteryTooLow" -> R.string.al_pre_battery
        "preaheatingDeactivatedFuelLevelTooLow" -> R.string.al_pre_fuel
        "preaheatingDeactivatedSetTheClock" -> R.string.al_pre_clock
        "checkTheBrakeLamp", "checkRightBrakeLamp", "checkLeftBrakeLamp" -> R.string.al_brake_lamp
        "retractableRoofMechanismFault" -> R.string.al_roof
        "roofOperationImpossibleTemperatureTooHigh" -> R.string.al_roof_hot
        "roofOperationImpossibleStartEngine" -> R.string.al_roof_engine
        "roofOperationImpossibleApplyParkingBreak" -> R.string.al_roof_brake
        "alertSteeringLock" -> R.string.al_steering_lock
        "electronicImmobiliserFault" -> R.string.al_immobiliser
        "hybridSystemFault", "hybridSystemFaultRepairedTheVehicle" -> R.string.al_hybrid
        "automaticHeadlampFault", "directionalHeadlampsFault" -> R.string.al_headlamp
        "washerLevelAlarm" -> R.string.al_washer
        "batteryKeyAlarm" -> R.string.al_key
        "trailerConnectionFault" -> R.string.al_trailer
        "underInflationTyreFault", "wheelPressureFault", "adjustTyrePressure", "tyreUnderInflation" -> R.string.al_tyre
        "frontLeftTyreNotMonitored", "frontRightTyreNotMonitored", "rearRightTyreNotMonitored", "rearLeftTyreNotMonitored" -> R.string.al_tyre_blind
        "limitedVisibilityAidsCamera" -> R.string.al_camera
        "electricModeNotAvailable" -> R.string.al_electric
        "checkSideLamps" -> R.string.al_side_lamps
        "frontFoglightFault" -> R.string.al_fog_front
        "rearFoglightFault" -> R.string.al_fog_rear
        "checkDirectionIndicator" -> R.string.al_indicator
        "checkReversingLamp" -> R.string.al_reversing
        "parkingAssistanceFault" -> R.string.al_park_assist
        "antipollutionFault" -> R.string.al_emissions
        "placeGearBoxToP" -> R.string.al_gear_p
        "riskOfIce" -> R.string.al_ice
        "parkingBreakFault", "parkingBrakeFault" -> R.string.al_parking_brake
        "activeSpoilerFault" -> R.string.al_spoiler
        "automaticBreakingSystemFault" -> R.string.al_auto_brake
        "automaticBreakingDeactived" -> R.string.al_auto_brake_off
        "automaticGearboxFault" -> R.string.al_gearbox
        "spareWheelFittedDrivingAidsDeactivated" -> R.string.al_spare
        "tupUpAdBlue" -> R.string.al_adblue
        "longPushToUnlockTankFault" -> R.string.al_tank
        else -> null
    }

    /** "someNewFault" → "Some new fault". */
    fun plain(text: String): String =
        if (text.isEmpty() || text.any { it.isWhitespace() }) text
        else text.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").lowercase().replaceFirstChar { it.uppercase() }
}
