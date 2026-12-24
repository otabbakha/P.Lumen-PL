package app.plumen.route

import app.plumen.car.Charger

/** A fast charger near the route: where along it (km from the start) and the extra way there and back (km). */
@kotlinx.serialization.Serializable
data class Candidate(val charger: Charger, val alongKm: Double, val detourKm: Double)

/** One charging stop: where, level on arrival and when leaving (%), charging time, energy and cost. */
@kotlinx.serialization.Serializable
data class Stop(
    val at: Candidate,
    val arriveSoc: Double,
    val departSoc: Double,
    val chargeMin: Int,
    val kwh: Double,
    val cost: Double,
    /** Other stations that would also fit here, best first. */
    val alternatives: List<Candidate>,
)

/**
 * The planned trip. [reachable] is false when no charger in reach was found for some part of the
 * way; [stops] then holds the stops up to there and [arriveSoc] the level after the last of them,
 * not at the destination.
 */
@kotlinx.serialization.Serializable
data class TripPlan(
    val road: Road,
    val stops: List<Stop>,
    val distanceKm: Double,
    val driveMin: Double,
    val totalMin: Double,
    val arriveSoc: Double,
    val reachable: Boolean,
)

/** Car and wishes for planning: levels in %, pack size in kWh, own consumption in kWh/100 km, DC price in €/kWh. */
@kotlinx.serialization.Serializable
data class PlanInput(
    val startSoc: Double,
    val minArriveSoc: Int,
    val maxChargeSoc: Int,
    val capacityKwh: Double,
    val consumption: Double,
    val dcPrice: Double,
    val preferred: Set<String> = emptySet(),
    /** The energy along the route with hills, wind and temperature; null: [consumption] all the way. */
    val energy: RouteEnergy? = null,
<<<<<<< HEAD
=======
    /** Average price at home, for what comes out of the battery; null: no costs are shown. */
    val homePrice: Double? = null,
>>>>>>> feature/route-cost
)

/**
 * Charging stops along a route, greedy and simple: drive as far as the battery allows (keeping
 * [PlanInput.minArriveSoc] in reserve), stop at a fast charger in the last part of that reach,
 * preferred networks first, then the furthest one, and charge to [PlanInput.maxChargeSoc].
 * [chosen] replaces the automatic choice for a stop (index → station); the rest is planned again.
 */
object RoutePlanner {
    /** Average speed for the extra way to a charger off the route. */
    private const val DETOUR_KMH = 50.0

    /**
     * The way without any stop, for as long as no stations are known: [TripPlan.arriveSoc] is the
     * level at the destination, below zero when the battery runs out before it, also on top of a hill.
     */
    fun direct(road: Road, input: PlanInput): TripPlan {
        val cap = input.capacityKwh.coerceAtLeast(10.0)
        val way = energy(road, input)
        val arrive = (input.startSoc - way.between(0.0, road.km) / cap * 100).coerceAtMost(100.0)
        // Also on top of a hill the reserve must still be there.
        val lowest = input.startSoc - way.needed(0.0, road.km) / cap * 100
        return TripPlan(road, emptyList(), road.km, road.minutes, road.minutes, if (lowest < 0) minOf(lowest, arrive) else arrive, lowest >= input.minArriveSoc)
    }

    private fun energy(road: Road, input: PlanInput) = input.energy ?: RouteEnergy.even(road.km, input.consumption.coerceIn(8.0, 40.0))

    fun plan(road: Road, candidates: List<Candidate>, input: PlanInput, chosen: Map<Int, Candidate> = emptyMap()): TripPlan {
        val cap = input.capacityKwh.coerceAtLeast(10.0)
        val cons = input.consumption.coerceIn(8.0, 40.0)
        fun socFor(km: Double) = km * cons / 100 / cap * 100
        val way = energy(road, input)
        fun percent(kwh: Double) = kwh / cap * 100

        val stops = mutableListOf<Stop>()
        var pos = 0.0
        var soc = input.startSoc
        var extraKm = 0.0; var extraMin = 0.0
        var reachable = true
        while (true) {
            val spare = soc - input.minArriveSoc
            val far = way.reach(pos, spare / 100 * cap)
            if (percent(way.needed(pos, road.km)) <= spare) break
            fun fits(c: Candidate) = c.alongKm <= far && percent(way.needed(pos, c.alongKm)) + socFor(c.detourKm / 2) <= spare
            val eligible = candidates.filter { c -> c.alongKm > pos + 1 && fits(c) }
            if (eligible.isEmpty() || stops.size >= 12) { reachable = false; break }
            val ranked = rank(eligible, pos, far - pos, input.preferred)
            val pick = chosen[stops.size]?.takeIf { c -> fits(c) } ?: ranked.first()
            val arrive = soc - percent(way.between(pos, pick.alongKm)) - socFor(pick.detourKm / 2)
            // Last stop: only as much as the rest of the way needs, plus 5 % on top of the reserve.
            val toEnd = percent(way.needed(pick.alongKm, road.km)) + socFor(pick.detourKm / 2) + input.minArriveSoc + 5
            val target = (if (toEnd <= input.maxChargeSoc) toEnd else input.maxChargeSoc.toDouble()).coerceAtLeast(arrive)
            val kwh = (target - arrive) / 100 * cap
            val minutes = chargeMinutes(kwh, pick.charger.maxKw)
            stops += Stop(pick, arrive, target, minutes, kwh, kwh * input.dcPrice, ranked.filter { it != pick }.take(4))
            extraKm += pick.detourKm
            extraMin += pick.detourKm / DETOUR_KMH * 60 + minutes
            pos = pick.alongKm
            soc = target - socFor(pick.detourKm / 2)
        }
        val arriveSoc = if (reachable) (soc - percent(way.between(pos, road.km))).coerceAtMost(100.0) else soc
        return TripPlan(road, stops, road.km + extraKm, road.minutes, road.minutes + extraMin, arriveSoc, reachable)
    }

    /** Best stations first: those in the last half of the reach before others, preferred networks first, then the furthest. */
    fun rank(eligible: List<Candidate>, pos: Double, reach: Double, preferred: Set<String>): List<Candidate> {
        val late = pos + reach * 0.5
        return eligible.sortedWith(
            compareByDescending<Candidate> { it.alongKm >= late }
                .thenByDescending { app.plumen.car.Chargers.matches(it.charger.operator, preferred) }
                .thenByDescending { it.alongKm - it.detourKm / 2 },
        )
    }

    /** Minutes to add [kwh]: fast chargers slow down as the battery fills, so about 70 % of the station power (at most 100 kW), plus 5 minutes to plug in. */
    fun chargeMinutes(kwh: Double, stationKw: Double?): Int {
        val kw = ((stationKw ?: 50.0).coerceIn(22.0, 150.0)).coerceAtMost(100.0) * 0.7
        return (kwh / kw * 60 + 5).toInt()
    }
}
