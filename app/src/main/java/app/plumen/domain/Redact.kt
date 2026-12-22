package app.plumen.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Removes personal data from everything that is copied or shared: VIN, account and location. */
object Redact {
    const val GONE = "<removed>"
    private val PERSONAL = setOf("vin", "id", "account", "email", "mail", "customer", "customerid", "customer_id", "userid", "firstname", "lastname", "phone", "address")
    private val PLACE = setOf("geometry", "coordinates", "latitude", "longitude", "altitude", "lat", "lon", "lng")
    private val SECRET = setOf("token", "access_token", "refresh_token", "id_token", "remote_refresh_token", "authorization", "password", "pin", "smscode", "otp", "client_secret")

    private val VIN = Regex("\\b(?=[A-HJ-NPR-Z0-9]*[0-9])[A-HJ-NPR-Z0-9]{17}\\b", RegexOption.IGNORE_CASE)
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val COORDS = Regex("-?\\d{1,3}\\.\\d{3,}\\s*[,;]\\s*-?\\d{1,3}\\.\\d{3,}")
    private val JWT = Regex("\\beyJ[A-Za-z0-9_-]{8,}(\\.[A-Za-z0-9_-]+)*")
    private val BEARER = Regex("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{8,}")
    private val PAIR = Regex("(?i)\\b((?:access_|refresh_|id_|remote_refresh_)?token|password|pin|sms_?code|otp|client_secret|code)(\"?\\s*[=:]\\s*\"?)[^\\s\"&,;}]+")

    /** Passwords, PIN, codes and tokens; these are not even stored. */
    fun secrets(s: String): String = s.replace(JWT, GONE).replace(BEARER, "$1 $GONE").replace(PAIR, "$1$2$GONE")

    fun text(s: String, keepLocation: Boolean = false): String {
        val out = secrets(s).replace(VIN, GONE).replace(EMAIL, GONE)
        return if (keepLocation) out else out.replace(COORDS, GONE)
    }

    fun json(e: JsonElement, keepLocation: Boolean = false): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) ->
            val key = k.lowercase()
            if (v !is JsonNull && (key in PERSONAL || key in SECRET || (!keepLocation && key in PLACE))) JsonPrimitive(GONE) else json(v, keepLocation)
        })
        is JsonArray -> JsonArray(e.map { json(it, keepLocation) })
        is JsonPrimitive -> if (e.isString) JsonPrimitive(text(e.content, keepLocation)) else e
    }
}
