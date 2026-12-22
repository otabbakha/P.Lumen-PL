package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.core.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Which remote functions the car's connected services include, from the answer of
 * "rights/vehicle". Codes end in a version number, so only their letters count.
 */
object CarRights {
    private const val DOORS = "NEE"
    private const val HORN_LIGHTS = "NEF"
    private const val CLIMATE = "NAS"
    private const val CHARGING = "NBM"

    /** Functions ("DOORS", "HORN", "LIGHTS") that are not included; empty when the answer says nothing about remote control. */
    fun missing(raw: String?): Set<String> {
        val services = runCatching { (AppJson.parseToJsonElement(raw ?: return emptySet()) as? JsonObject)?.get("services") as? JsonObject }.getOrNull() ?: return emptySet()
        val codes = services.values.flatMap { (it as? JsonArray).orEmpty() }.mapNotNull { it.str("code")?.uppercase() }
        fun has(prefix: String) = codes.any { it.startsWith(prefix) }
        if (listOf(DOORS, HORN_LIGHTS, CLIMATE, CHARGING).none(::has)) return emptySet()
        return buildSet {
            if (!has(DOORS)) add("DOORS")
            if (!has(HORN_LIGHTS)) { add("HORN"); add("LIGHTS") }
        }
    }
}
