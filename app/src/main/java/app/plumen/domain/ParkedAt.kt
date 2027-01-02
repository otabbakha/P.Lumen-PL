package app.plumen.domain

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The shop or museum whose car park the car stands on, read from a tile of the map: it knows the ways
 * between the parking bays and the shops with their names. Better no name than a wrong one, so at the
 * kerb, or with two shops about as near, there is none.
 */
object ParkedAt {
    const val ZOOM = 14
    private const val AISLE_M = 15.0
    private const val SHOP_M = 80.0
    /** The next shop has to be this much farther away. */
    private const val CLEARLY = 1.5
    /** Everything that counts lies closer than this; a tile that begins closer is needed too. */
    private const val REACH_M = 130.0
    private const val WORLD_M = 40_075_016.7

    /** Closer to a street, it may as well stand at the kerb: a position can be some metres off. */
    private const val KERB_M = 12.0

    private val NAMED = setOf("supermarket", "museum", "zoo", "castle")
    /** These have car parks too, but the map has them in the middle of large buildings: they only speak against a name. */
    private val SHOPS = NAMED + setOf("department_store", "mall", "doityourself", "garden_centre", "furniture")
    private val ROADS = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "minor", "busway")

    data class Shop(val name: String, val cls: String, val sub: String, val lat: Double, val lon: Double, val id: Long?)
    data class Tile(val x: Int, val y: Int)

    /** The tiles to look at: one, and its neighbours when the car stands near the edge. */
    fun tiles(lat: Double, lon: Double): List<Tile> {
        val (x, y) = at(lat, lon)
        val w = REACH_M / metresPerTile(lat)
        val last = (1 shl ZOOM) - 1
        fun both(v: Double) = listOf((v - w).toInt(), (v + w).toInt()).map { it.coerceIn(0, last) }.distinct()
        return both(x).flatMap { tx -> both(y).map { Tile(tx, it) } }
    }

    /** [tiles] as they came from the map service; null without a clear answer, also for a tile that can't be read. */
    fun shop(lat: Double, lon: Double, tiles: Map<Tile, ByteArray>): Shop? = runCatching {
        val (cx, cy) = at(lat, lon)
        val m = metresPerTile(lat)
        var aisle = Double.MAX_VALUE; var road = Double.MAX_VALUE
        val shops = mutableListOf<Pair<Shop, Double>>()
        tiles.forEach { (tile, bytes) ->
            fun metres(layer: MapTile.Layer, p: MapTile.Pt) =
                (tile.x + p.x.toDouble() / layer.extent - cx) * m to (tile.y + p.y.toDouble() / layer.extent - cy) * m
            MapTile.read(bytes, setOf("transportation", "poi")) { layer, f ->
                if (layer.name == "poi") {
                    val name = ((f.tags["name:latin"] ?: f.tags["name"]) as? String)?.trim().orEmpty(); val sub = f.tags["subclass"] as? String
                    val p = f.parts.firstOrNull()?.firstOrNull()
                    if (name.isNotEmpty() && sub in SHOPS && p != null) {
                        val (dx, dy) = metres(layer, p)
                        val (la, lo) = place(tile.x + p.x.toDouble() / layer.extent, tile.y + p.y.toDouble() / layer.extent)
                        shops += Shop(name, f.tags["class"] as? String ?: "", sub!!, la, lo, f.id) to hypot(dx, dy)
                    }
                } else {
                    val isAisle = f.tags["service"] == "parking_aisle"
                    if (isAisle || f.tags["class"] in ROADS) f.parts.forEach { line ->
                        val d = distance(line.map { metres(layer, it) })
                        if (isAisle) aisle = minOf(aisle, d) else road = minOf(road, d)
                    }
                }
            }
        }
        if (aisle > AISLE_M || aisle >= road || road < KERB_M) return null
        // A shop near the edge is in both tiles, and a large one can be there twice.
        val near = shops.sortedBy { it.second }.distinctBy { it.first.name.lowercase() }
        val first = near.firstOrNull()?.takeIf { it.second <= SHOP_M } ?: return null
        first.first.takeIf { it.sub in NAMED && (near.size < 2 || near[1].second >= CLEARLY * first.second) }
    }.getOrNull()

    private fun metresPerTile(lat: Double) = WORLD_M * cos(Math.toRadians(lat)) / (1 shl ZOOM)

    /** Where a position lies, counted in tiles from the north-west. */
    internal fun at(lat: Double, lon: Double): Pair<Double, Double> {
        val n = (1 shl ZOOM).toDouble()
        return (lon + 180) / 360 * n to (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2 * n
    }

    private fun place(x: Double, y: Double): Pair<Double, Double> {
        val n = (1 shl ZOOM).toDouble()
        return Math.toDegrees(atan(sinh(PI * (1 - 2 * y / n)))) to x / n * 360 - 180
    }

    /** From the car (0, 0) to a line. */
    private fun distance(line: List<Pair<Double, Double>>): Double {
        if (line.size < 2) return Double.MAX_VALUE
        return line.zipWithNext().minOf { (a, b) ->
            val dx = b.first - a.first; val dy = b.second - a.second
            val len = dx * dx + dy * dy
            val t = if (len == 0.0) 0.0 else (-(a.first * dx + a.second * dy) / len).coerceIn(0.0, 1.0)
            hypot(a.first + t * dx, a.second + t * dy)
        }
    }
}
