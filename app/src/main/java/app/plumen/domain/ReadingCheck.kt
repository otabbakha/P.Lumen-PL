package app.plumen.domain

/**
 * Values no car can have are not taken over, right after an answer was read and before anything is recorded or
 * worked out from it. The battery level has its own check, see [LevelDoubt].
 */
object ReadingCheck {
    /** kv keys, each with the car: the last mileage that was held back, and how often something was. */
    const val ODO = "odo_doubt"
    const val COUNTS = "held_back"
    private const val MAX_KMH = 250.0
    /** The mileage may be rounded differently in two answers (km). */
    private const val ROUNDING = 0.5
    private val TEMPS = -45.0..60.0

    enum class What { LEVEL, MILEAGE, TEMPERATURE, PLACE }

    /** A mileage [said] at [ts] that cannot be true: [kept] stays until a newer report says it again. */
    data class Odo(val ts: Long, val said: Double, val kept: Double) {
        fun encode() = "$ts;$said;$kept"
    }

    fun odo(s: String?): Odo? = s?.split(';')?.takeIf { it.size == 3 }?.let { (a, b, c) -> Odo(a.toLongOrNull() ?: return null, b.toDoubleOrNull() ?: return null, c.toDoubleOrNull() ?: return null) }

    /** Whether this is a place on earth; 0/0 in the sea off Africa means "unknown". */
    fun place(lat: Double?, lon: Double?): Boolean = lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    data class Result(val status: VehicleStatus, val odo: Odo?, val held: Set<What>)

    /** [read] without what cannot be true. [prev]: the reading before, [last]: the mileage held back last. */
    fun clean(read: VehicleStatus, prev: VehicleStatus?, last: Odo?): Result {
        val held = mutableSetOf<What>()
        var s = read
        if (s.outsideTemp != null && s.outsideTemp !in TEMPS) { s = s.copy(outsideTemp = null); held += What.TEMPERATURE }
        if ((s.latitude != null || s.longitude != null) && !place(s.latitude, s.longitude)) {
            s = s.copy(latitude = null, longitude = null, altitude = null, positionAt = null, heading = null); held += What.PLACE
        }
        val doubt = odometer(read, prev, last)
        if (doubt != null) { s = s.copy(odometerKm = doubt.kept, odometerAt = prev?.odometerAt); held += What.MILEAGE }
        else if (read.odometerKm == 0.0) s = s.copy(odometerKm = null, odometerAt = null)
        return Result(s, doubt, held)
    }

    private fun time(s: VehicleStatus) = s.odometerAt ?: s.reportedAt ?: s.updatedAt ?: s.fetchedAt

    private fun odometer(s: VehicleStatus, prev: VehicleStatus?, last: Odo?): Odo? {
        val new = s.odometerKm ?: return null
        val old = prev?.odometerKm?.takeIf { it > 0 } ?: return null
        val at = time(s)
        val km = new - old
        val hours = (at - time(prev)).coerceAtLeast(0) / 3600.0
        // The time of the mileage may be some minutes off.
        if (new > 0 && km >= -ROUNDING && km <= (hours + 0.1) * MAX_KMH) return null
        // A newer report says the same: then it is true, whatever it means.
        if (new > 0 && last != null && last.kept == old && at > last.ts && new >= last.said - ROUNDING && new - last.said <= ((at - last.ts) / 3600.0 + 0.1) * MAX_KMH) return null
        return if (last != null && last.ts == at && last.said == new) last else Odo(at, new, old)
    }

    /** "LEVEL:1;PLACE:2" with [held] added. */
    fun count(saved: String?, held: Set<What>): String {
        val n = counts(saved)
        return What.entries.associateWith { (n[it] ?: 0) + if (it in held) 1 else 0 }.filterValues { it > 0 }.entries.joinToString(";") { "${it.key.name}:${it.value}" }
    }

    fun counts(saved: String?): Map<What, Int> = saved.orEmpty().split(';').mapNotNull { e ->
        val (k, v) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        (What.entries.firstOrNull { it.name == k } ?: return@mapNotNull null) to (v.toIntOrNull() ?: return@mapNotNull null)
    }.toMap()
}
