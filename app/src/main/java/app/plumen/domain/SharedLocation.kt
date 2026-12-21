package app.plumen.domain

import java.net.URLDecoder

/** A place another app shared with P.Lumen: position and, if the text has one, a name. */
data class SharedPoint(val lat: Double, val lon: Double, val label: String? = null)

/**
 * Reads a position from what other apps share: geo: addresses and the usual map links
 * (OpenStreetMap, Apple Maps, Google Maps with coordinates in the link, Organic Maps, …) or plain
 * "lat, lon" text. Short links that only a server can resolve (e.g. maps.app.goo.gl) give null:
 * P.Lumen does not ask other services to open them.
 */
object SharedLocation {
    private const val NUM = """(-?\d{1,3}(?:\.\d+)?)"""
    private val PAIR = Regex("""$NUM\s*,\s*$NUM""")

    fun parse(text: String?): SharedPoint? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        // A link inside a longer text ("Look here: https://…").
        val link = Regex("""(geo:[^\s]+|https?://[^\s]+)""").find(t)?.value
        if (link != null) return fromLink(link) ?: pair(t.replace(link, ""))?.let { it.copy(label = labelOf(t, link)) }
        return pair(t)
    }

    private fun fromLink(raw: String): SharedPoint? {
        val s = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        if (s.startsWith("geo:", ignoreCase = true)) {
            // geo:lat,lon?q=lat,lon(Label)  or  geo:0,0?q=lat,lon(Label)  or  geo:lat,lon
            val q = s.substringAfter("q=", "").takeIf { it.isNotEmpty() }
            val label = q?.let { Regex("""\(([^)]*)\)""").find(it)?.groupValues?.get(1)?.trim()?.ifEmpty { null } }
            val fromQ = q?.let { pair(it) }
            val head = pair(s.removePrefix("geo:").substringBefore('?').substringBefore(';'))
            val p = fromQ ?: head?.takeIf { it.lat != 0.0 || it.lon != 0.0 }
            return p?.copy(label = label)
        }
        // OpenStreetMap: ?mlat=..&mlon=..  or  #map=zoom/lat/lon
        val mlat = Regex("""[?&]mlat=$NUM""").find(s)?.groupValues?.get(1)
        val mlon = Regex("""[?&]mlon=$NUM""").find(s)?.groupValues?.get(1)
        if (mlat != null && mlon != null) return valid(mlat.toDouble(), mlon.toDouble())
        Regex("""#map=\d+(?:\.\d+)?/$NUM/$NUM""").find(s)?.let { return valid(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        // Query parameters with "lat,lon": q, ll, query, daddr, destination, center, sll.
        for (key in listOf("q", "query", "ll", "daddr", "destination", "center", "sll")) {
            Regex("""[?&]$key=$NUM\s*,\s*$NUM""").find(s)?.let { return valid(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        }
        // Google Maps place links: …/@lat,lon,17z  or  !3dlat!4dlon
        Regex("""!3d$NUM!4d$NUM""").find(s)?.let { return valid(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        Regex("""/@$NUM,$NUM""").find(s)?.let { return valid(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        return null
    }

    private fun pair(s: String): SharedPoint? =
        PAIR.find(s)?.let { valid(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }

    private fun valid(lat: Double, lon: Double): SharedPoint? =
        if (lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)) SharedPoint(lat, lon) else null

    /** Text before the link as the name, e.g. "Lindenstraße 12\nhttps://…". */
    private fun labelOf(t: String, link: String): String? =
        t.substringBefore(link).trim().lines().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 }

    /** Name for a link that has a position: the text before the link, if any. */
    fun withLabel(text: String?): SharedPoint? {
        val p = parse(text) ?: return null
        if (p.label != null) return p
        val t = text.orEmpty()
        val link = Regex("""(geo:[^\s]+|https?://[^\s]+)""").find(t)?.value ?: return p
        return p.copy(label = labelOf(t, link))
    }
}
