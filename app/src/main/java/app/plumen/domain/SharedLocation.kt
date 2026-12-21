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
    /** Exactly "lat, lon" and nothing else (a pasted pair, or the head of a geo: address). */
    private val ONLY = Regex("""^\s*$NUM\s*,\s*$NUM\s*$""")
    /** A pair inside other text: both numbers need 3+ decimals, so "Hauptstr. 5, 12345 Berlin" or "4, 20 Uhr" never count. */
    private val PRECISE = Regex("""(?<![\w.,-])(-?\d{1,3}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})(?![\d.])""")
    private val LINK = Regex("""(geo:[^\n]+|https?://[^\s]+)""")

    fun parse(text: String?): SharedPoint? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        // A link inside a longer text ("Look here: https://…").
        val link = LINK.find(t)?.value
        if (link != null) return fromLink(link) ?: pair(t.replace(link, ""))?.let { it.copy(label = labelOf(t, link)) }
        return pair(t)
    }

    private val SHORT = Regex("""https?://(?:maps\.app\.goo\.gl|goo\.gl/maps)/[^\s]+""", RegexOption.IGNORE_CASE)

    /** A Google Maps short link in the text: it holds no position, only Google can tell where it points. */
    fun shortLink(text: String?): String? = SHORT.find(text.orEmpty())?.value

    fun isShortLink(url: String): Boolean = SHORT.matches(url)

    /**
     * Text to search for when a share has no readable position but names a place,
     * e.g. "Lindenstraße 12, 80331 München\nhttps://maps.app.goo.gl/…". Null if nothing is left.
     */
    fun searchText(text: String?): String? =
        text.orEmpty().replace(LINK, " ").lines().map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }.joinToString(", ").takeIf { it.length in 3..120 }

    private fun fromLink(raw: String): SharedPoint? {
        val s = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        if (s.startsWith("geo:", ignoreCase = true)) {
            // geo:lat,lon?q=lat,lon(Label)  or  geo:0,0?q=lat,lon(Label)  or  geo:lat,lon
            val q = s.substringAfter("q=", "").takeIf { it.isNotEmpty() }
            val label = q?.let { Regex("""\(([^)]*)\)""").find(it)?.groupValues?.get(1)?.trim()?.ifEmpty { null } }
            val fromQ = q?.let { pair(it.substringBefore('(')) }
            val head = ONLY.find(s.removePrefix("geo:").substringBefore('?').substringBefore(';').split(',').take(2).joinToString(","))?.let { of(it) }
            return (fromQ ?: head)?.copy(label = label)
        }
        // OpenStreetMap: ?mlat=..&mlon=..  or  #map=zoom/lat/lon
        val mlat = Regex("""[?&]mlat=$NUM(?![\d.])""").find(s)?.groupValues?.get(1)
        val mlon = Regex("""[?&]mlon=$NUM(?![\d.])""").find(s)?.groupValues?.get(1)
        if (mlat != null && mlon != null) return valid(mlat.toDouble(), mlon.toDouble())
        Regex("""#map=\d+(?:\.\d+)?/$NUM/$NUM(?![\d.])""").find(s)?.let { return of(it) }
        // Fields that hold only coordinates.
        for (key in listOf("ll", "center", "sll")) {
            Regex("""[?&]$key=$NUM\s*,\s*$NUM(?![\d.])""").find(s)?.let { return of(it) }
        }
        // Fields that may hold an address instead: the strict rules for free text apply.
        for (key in listOf("q", "query", "daddr", "destination")) {
            Regex("""[?&]$key=([^&#]*)""").find(s)?.let { m -> pair(m.groupValues[1])?.let { return it } }
        }
        // Google Maps place links: …/@lat,lon,17z  or  !3dlat!4dlon
        Regex("""!3d$NUM!4d$NUM(?![\d.])""").find(s)?.let { return of(it) }
        Regex("""/@$NUM,$NUM(?![\d.])""").find(s)?.let { return of(it) }
        return null
    }

    /** Free text: either exactly a pair, or a precise pair somewhere in it. */
    private fun pair(s: String): SharedPoint? = (ONLY.find(s) ?: PRECISE.find(s))?.let { of(it) }

    private fun of(m: MatchResult): SharedPoint? = valid(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())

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
        val link = LINK.find(t)?.value ?: return p
        return p.copy(label = labelOf(t, link))
    }
}
