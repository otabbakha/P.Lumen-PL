package app.plumen.domain

/**
 * What changes the range of this car, from its own trips. Each influence is looked at alone: only trips that are
 * alike in the two other things are compared, so that a cold month full of motorway trips says nothing about the
 * cold. Wind, rain, hills and the load of the car are not known.
 */
object RangeTips {
    enum class Kind { COLD, FAST, SHORT }

    /** [lessKm]: so much less range on a full battery, from [trips] trips on both sides. [band]: of [Stats.tempBands], only for [Kind.COLD]. */
    data class Tip(val kind: Kind, val lessKm: Double, val trips: Int, val km: Double, val band: Int? = null)

    /** [collecting]: there are too few trips for any comparison. Without that and without [tips] nothing makes a difference. */
    data class Result(val tips: List<Tip>, val collecting: Boolean)

    /** Limits of the classes: average speed (km/h) and distance (km). */
    const val SLOW = 40.0
    const val FAST = 80.0
    const val SHORT = 8.0
    const val LONG = 30.0
    /** The band everything colder is compared with, 10–20 °C. */
    const val MILD = 2

    private const val MIN_TRIPS = 5
    private const val MIN_KM = 100.0
    /** A percent of the battery is much for a short trip: many are needed before the sum is right. */
    private const val SHORT_TRIPS = 10
    private const val SHORT_KM = 40.0
    /** At least so much more consumption. */
    private const val CLEAR = 1.08
    private const val YEAR = 365 * 86400L

    private class Drive(val km: Double, val kwh: Double, val temp: Int, val speed: Int, val length: Int)

    /**
     * [groups] as in the list of trips, their energy worked out alike; [fullKwh]: see [Stats.fullKwh].
     * Only for a car that is known to be all electric: in a plug-in hybrid the engine takes over a part that varies.
     */
    fun of(groups: List<TripGroup>, powertrain: Powertrain?, fullKwh: Double?, now: Long): Result? {
        if (powertrain != Powertrain.ELECTRIC || fullKwh == null || fullKwh <= 0) return null
        val drives = groups.filter { it.startTs in now - YEAR..now }.mapNotNull(::drive)
        val cold = (0 until MILD).map { band -> band to compare(drives, { it.temp == band }, { it.temp == MILD }, { it.speed to it.length }) }
        val fast = compare(drives, { it.speed == 2 }, { it.speed == 1 }, { it.temp to it.length })
        val short = compare(drives, { it.length == 0 }, { it.length == 1 }, { it.temp to it.speed }, SHORT_TRIPS, SHORT_KM)
        fun tip(kind: Kind, c: Compared?, band: Int? = null) = c?.takeIf { it.clear }?.let { Tip(kind, fullKwh / it.other * 100 - fullKwh / it.per100 * 100, it.trips, it.km, band) }
        val tips = listOfNotNull(cold.mapNotNull { (band, c) -> tip(Kind.COLD, c, band) }.maxByOrNull { it.trips }, tip(Kind.FAST, fast), tip(Kind.SHORT, short))
        return Result(tips.sortedByDescending { it.lessKm }, collecting = cold.all { it.second == null } && fast == null && short == null)
    }

    private fun drive(g: TripGroup): Drive? {
        val known = g.trips.filter { it.kwh != null }
        val km = known.sumOf { it.distanceKm }
        val temp = g.temp ?: return null
        if (km <= 0 || km < g.distanceKm * 0.95 || g.drivingSec <= 0) return null
        val speed = g.distanceKm / (g.drivingSec / 3600.0)
        return Drive(
            km, known.sumOf { it.kwh!! }, Stats.tempBand(temp),
            speed = if (speed < SLOW) 0 else if (speed <= FAST) 1 else 2,
            length = if (g.distanceKm < SHORT) 0 else if (g.distanceKm <= LONG) 1 else 2,
        )
    }

    /** Consumption (kWh/100 km) of the one side and of the [other], over the same mix of everything else. */
    private class Compared(val per100: Double, val other: Double, val trips: Int, val km: Double, val clear: Boolean)

    /** Null with too few trips on one side. Trips without a counterpart on the other side count for nothing. */
    private fun compare(drives: List<Drive>, one: (Drive) -> Boolean, two: (Drive) -> Boolean, rest: (Drive) -> Any, minTrips: Int = MIN_TRIPS, minKm: Double = MIN_KM): Compared? {
        val a = drives.filter(one).groupBy(rest); val b = drives.filter(two).groupBy(rest)
        val both = a.keys intersect b.keys
        val left = both.flatMap { a.getValue(it) }; val right = both.flatMap { b.getValue(it) }
        if (left.size < minTrips || left.sumOf { it.km } < minKm || right.size < MIN_TRIPS || right.sumOf { it.km } < MIN_KM) return null
        val (x, y) = mix(left, right, rest) ?: return null
        // A single long trip must not make the difference.
        val sure = listOf(left - left.maxBy { it.km } to right, left to right - right.maxBy { it.km }).all { (l, r) -> mix(l, r, rest)?.let { (x, y) -> x >= y * CLEAR } == true }
        return Compared(x, y, left.size + right.size, (left + right).sumOf { it.km }, clear = x >= y * CLEAR && sure)
    }

    /** The averages of both sides. A class counts by its kilometres, on both sides the same; the side with fewer of them limits it. */
    private fun mix(left: List<Drive>, right: List<Drive>, rest: (Drive) -> Any): Pair<Double, Double>? {
        val a = left.groupBy(rest); val b = right.groupBy(rest)
        var weights = 0.0; var x = 0.0; var y = 0.0
        for (k in a.keys intersect b.keys) {
            val l = a.getValue(k); val r = b.getValue(k)
            val lk = l.sumOf { it.km }; val rk = r.sumOf { it.km }
            val w = lk * rk / (lk + rk)
            weights += w; x += w * l.sumOf { it.kwh } / lk * 100; y += w * r.sumOf { it.kwh } / rk * 100
        }
        return if (weights > 0 && y > 0) x / weights to y / weights else null
    }
}
