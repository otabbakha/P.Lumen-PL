package app.plumen.domain

import app.plumen.core.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One of the vehicle's four preconditioning programs. [days] runs Monday..Sunday.
 * An unused slot has hour 34 / minute 7 (the vehicle's own marker for "empty").
 */
data class ClimateProgram(val slot: Int, val days: List<Boolean>, val hour: Int, val minute: Int, val on: Boolean) {
    val empty: Boolean get() = hour !in 0..23

    companion object {
        fun empty(slot: Int) = ClimateProgram(slot, List(7) { false }, 34, 7, false)
    }
}

object Programs {
    /** Always four slots, 1..4, from the command JSON kept in [VehicleStatus.programsJson]. */
    fun parse(json: String?): List<ClimateProgram> {
        val o = runCatching { AppJson.parseToJsonElement(json ?: "") as? JsonObject }.getOrNull()
        return (1..4).map { i ->
            val p = o?.get("program$i") as? JsonObject ?: return@map ClimateProgram.empty(i)
            val hour = (p["hour"] as? JsonPrimitive)?.intOrNull ?: 34
            val minute = (p["minute"] as? JsonPrimitive)?.intOrNull ?: 7
            val days = (p["day"] as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull == 1 }?.let { d -> List(7) { d.getOrElse(it) { false } } } ?: List(7) { false }
            ClimateProgram(i, days, hour, minute, (p["on"] as? JsonPrimitive)?.intOrNull == 1)
        }
    }

    /** Command JSON with program1..program4; slots not in [list] are sent empty so the car keeps the shape. */
    fun toJson(list: List<ClimateProgram>): String = buildJsonObject {
        for (i in 1..4) {
            val p = list.firstOrNull { it.slot == i }?.takeIf { !it.empty } ?: ClimateProgram.empty(i)
            putJsonObject("program$i") {
                putJsonArray("day") { p.days.forEach { add(JsonPrimitive(if (it) 1 else 0)) } }
                put("hour", p.hour)
                put("minute", p.minute)
                put("on", if (p.on && p.days.any { it }) 1 else 0)
            }
        }
    }.toString()
}
