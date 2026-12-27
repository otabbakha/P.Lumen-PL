package app.plumen.route

import app.plumen.car.Charger
import app.plumen.car.Chargers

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
    /** Not [reachable]: how far along the route the car gets with these stops (km). */
    val reachKm: Double? = null,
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
    /** Never stop at any other network than [preferred]. */
    val only: Boolean = false,
    /** The energy along the route with hills, wind and temperature; null: [consumption] all the way. */
    val energy: RouteEnergy? = null,
    /** Average price at home, for what comes out of the battery; null: no costs are shown. */
    val homePrice: Double? = null,
)

/**
 * Charging stops along a route, greedy and simple: drive as far as the battery allows (keeping
 * [PlanInput.minArriveSoc] in reserve), stop at a fast charger in the last part of that reach,
 * preferred networks first, then the furthest one, and charge to [PlanInput.maxChargeSoc].
 * With [PlanInput.only] all other networks are left out from the start, but where their stations next to
 * the road are too far apart, also those further away are taken, see [FURTHER_KM].
 * Where that is no preferred network, a second pass looks for one earlier on the way, see [prefer].
 * [chosen] replaces the automatic choice for a stop (index → station); the rest is planned again.
 */
object RoutePlanner {
    /** Average speed for the extra way to a charger off the route. */
    private const val DETOUR_KMH = 50.0
    /** A preferred network may make the whole trip this much longer (minutes), never more. */
    private const val PREFER_MAX_MIN = 15.0
    /** It is not worth a stop for less than this (%). */
    private const val PREFER_MIN_SOC = 10.0
    /** So many preferred stations are tried for each stop. */
    private const val PREFER_TRIES = 3
    private const val ALTERNATIVES = 4
    /** The extra way there and back to a station next to the road (km), about 2.5 km off it. */
    private const val NEAR_KM = 7.0
    /** The extra way with [PlanInput.only], as far as it takes to reach the destination (km). */
    private val FURTHER_KM = listOf(NEAR_KM, 13.0, 26.0)

    /** A station with what the choice needs: whether its network is preferred, and how far it gets the car. */
    private class Site(val at: Candidate, val liked: Boolean) {
        val gain = at.alongKm - at.detourKm / 2
    }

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
        // Looked up once: the names are compared again and again otherwise.
        val sites = candidates.map { Site(it, input.preferred.isNotEmpty() && Chargers.matches(it.charger.operator, input.preferred)) }
        if (input.only) return onlyLiked(road, sites.filter { it.liked }, input, chosen)
        return preferLiked(road, sites.filter { it.at.detourKm <= NEAR_KM }, input, chosen)
    }

    /** The first plan that reaches the destination, or the one that gets the furthest. */
    private fun onlyLiked(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan {
        val plans = FURTHER_KM.map { km ->
            drive(road, sites.filter { it.at.detourKm <= km }, input, chosen).also { if (it.reachable) return it }
        }
        return plans.maxBy { it.reachKm ?: 0.0 }
    }

    private fun preferLiked(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan {
        val first = drive(road, sites, input, chosen)
        return if (first.reachable && sites.any { it.liked }) prefer(road, sites, input, chosen, first) else first
    }

    /**
     * The second pass: from the first stop on, one without a preferred network is swapped for a preferred
     * station that comes earlier, when [first] gains a preferred stop by it and loses nothing that counts:
     * no more stops, at most [PREFER_MAX_MIN] longer. Everything up to the last stop in [chosen] stays.
     */
    private fun prefer(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>, first: TripPlan): TripPlan {
        val liked = sites.filter { it.liked }.mapTo(HashSet()) { it.at }
        fun count(p: TripPlan) = p.stops.count { it.at in liked }
        var best = first
        var i = (chosen.keys.maxOrNull() ?: -1) + 1
        while (i < best.stops.size) {
            if (best.stops[i].at !in liked) {
                val before = best.stops.take(i)
                val now = count(best)
                best = Leg(road, input, before).eligible(sites).filter { it.liked }.sortedByDescending { it.gain }.take(PREFER_TRIES)
                    .firstNotNullOfOrNull { site ->
                        drive(road, sites, input, mapOf(i to site.at), before).takeIf { p ->
                            p.reachable && p.stops.size <= first.stops.size && count(p) > now &&
                                p.totalMin <= first.totalMin + PREFER_MAX_MIN &&
                                p.stops[i].let { it.departSoc - it.arriveSoc } >= PREFER_MIN_SOC
                        }
                    } ?: best
            }
            i++
        }
        return best
    }

    /** Where the car is after the stops so far, with what is left in the battery, and what it can reach from there. */
    private class Leg(private val road: Road, private val input: PlanInput, stops: List<Stop>) {
        val cap = input.capacityKwh.coerceAtLeast(10.0)
        private val cons = input.consumption.coerceIn(8.0, 40.0)
        val way = energy(road, input)
        val pos = stops.lastOrNull()?.at?.alongKm ?: 0.0
        val soc = stops.lastOrNull()?.let { it.departSoc - socFor(it.at.detourKm / 2) } ?: input.startSoc
        private val spare = soc - input.minArriveSoc
        val far = way.reach(pos, spare / 100 * cap)

        fun socFor(km: Double) = km * cons / 100 / cap * 100
        fun percent(kwh: Double) = kwh / cap * 100
        fun lasts() = percent(way.needed(pos, road.km)) <= spare
        fun fits(c: Candidate) = c.alongKm <= far && percent(way.needed(pos, c.alongKm)) + socFor(c.detourKm / 2) <= spare
        fun eligible(sites: List<Site>) = sites.filter { it.at.alongKm > pos + 1 && fits(it.at) }
    }

    /** Plans from the stops [before] on: the car drives on until the battery asks for the next stop. */
    private fun drive(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>, before: List<Stop> = emptyList()): TripPlan {
        val stops = before.toMutableList()
        var reachable = true
        var leg = Leg(road, input, stops)
        while (!leg.lasts()) {
            val eligible = leg.eligible(sites)
            if (eligible.isEmpty() || stops.size >= 12) { reachable = false; break }
            val ranked = rank(eligible, leg.pos, leg.far - leg.pos)
            val pick = chosen[stops.size]?.takeIf { leg.fits(it) } ?: ranked.first().at
            stops += stop(leg, road, input, pick, others(ranked, pick))
            leg = Leg(road, input, stops)
        }
        val extraKm = stops.sumOf { it.at.detourKm }
        val extraMin = stops.sumOf { it.at.detourKm / DETOUR_KMH * 60 + it.chargeMin }
        val arriveSoc = if (reachable) (leg.soc - leg.percent(leg.way.between(leg.pos, road.km))).coerceAtMost(100.0) else leg.soc
        return TripPlan(road, stops, road.km + extraKm, road.minutes, road.minutes + extraMin, arriveSoc, reachable, if (reachable) null else leg.far.coerceIn(0.0, road.km))
    }

    private fun stop(leg: Leg, road: Road, input: PlanInput, pick: Candidate, others: List<Candidate>): Stop {
        val arrive = leg.soc - leg.percent(leg.way.between(leg.pos, pick.alongKm)) - leg.socFor(pick.detourKm / 2)
        // Last stop: only as much as the rest of the way needs, plus 5 % on top of the reserve.
        val toEnd = leg.percent(leg.way.needed(pick.alongKm, road.km)) + leg.socFor(pick.detourKm / 2) + input.minArriveSoc + 5
        val target = (if (toEnd <= input.maxChargeSoc) toEnd else input.maxChargeSoc.toDouble()).coerceAtLeast(arrive)
        val kwh = (target - arrive) / 100 * leg.cap
        return Stop(pick, arrive, target, chargeMinutes(kwh, pick.charger.maxKw), kwh, kwh * input.dcPrice, others)
    }

    /** The best other stations. When neither they nor [pick] are of a preferred network, the furthest one that is comes last, even if it costs a stop more. */
    private fun others(ranked: List<Site>, pick: Candidate): List<Candidate> {
        val rest = ranked.filter { it.at != pick }
        val top = rest.take(ALTERNATIVES)
        val liked = if (top.any { it.liked } || ranked.any { it.liked && it.at == pick }) null else rest.filter { it.liked }.maxByOrNull { it.gain }
        return (if (liked == null) top else top.take(ALTERNATIVES - 1) + liked).map { it.at }
    }

    /** Best stations first: those in the last half of the reach before others, preferred networks first, then the furthest. */
    private fun rank(eligible: List<Site>, pos: Double, reach: Double): List<Site> {
        val late = pos + reach * 0.5
        return eligible.sortedWith(
            compareByDescending<Site> { it.at.alongKm >= late }
                .thenByDescending { it.liked }
                .thenByDescending { it.gain },
        )
    }

    /** Minutes to add [kwh]: fast chargers slow down as the battery fills, so about 70 % of the station power (at most 100 kW), plus 5 minutes to plug in. */
    fun chargeMinutes(kwh: Double, stationKw: Double?): Int {
        val kw = ((stationKw ?: 50.0).coerceIn(22.0, 150.0)).coerceAtMost(100.0) * 0.7
        return (kwh / kw * 60 + 5).toInt()
    }
}
