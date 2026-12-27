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
    /** Charged beyond [PlanInput.maxChargeSoc], because that saves a stop at another network. */
    val more: Boolean = false,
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
 * Charging stops along a route. Without a preferred network greedy and simple: drive as far as the battery
 * allows (keeping [PlanInput.minArriveSoc] in reserve), stop at the furthest fast charger in the last part of
 * that reach, and charge to [PlanInput.maxChargeSoc]. Preferred networks are used as far as possible, see
 * [preferLiked].
 * With [PlanInput.only] all other networks are left out from the start, but where their stations next to
 * the road are too far apart, also those further away are taken, see [FURTHER_KM].
 * [chosen] replaces the automatic choice for a stop (index → station); the rest is planned again.
 */
object RoutePlanner {
    /** Average speed for the extra way to a charger off the route. */
    private const val DETOUR_KMH = 50.0
    /** Preferred networks may make the whole trip a tenth of the driving time longer, within these limits (minutes). */
    private const val SAVE_MIN = 15.0
    private const val SAVE_MAX = 30.0
    /** Two plans that differ by less from other networks (kWh) are the same; then the time counts. */
    private const val SAME_KWH = 2.0
    /** The highest level at the last stop of a preferred network when that saves a stop (%). */
    const val MORE_SOC = 90.0
    /** On top of the reserve where only as much is charged as needed (%). */
    private const val SPARE_SOC = 5.0
    /** Above this level the car takes in at most [SLOW_KW]: an estimate for all cars. */
    private const val SLOW_SOC = 80.0
    private const val SLOW_KW = 25.0
    private const val MAX_STOPS = 12
    /** It is not worth a stop for less than this (%). */
    private const val PREFER_MIN_SOC = 10.0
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
        val near = sites.filter { it.at.detourKm <= NEAR_KM }
        if (input.only) return onlyLiked(road, sites.filter { it.liked }, input, chosen)
        val plain = drive(road, near, input, chosen)
        if (!plain.reachable || plain.stops.isEmpty() || sites.none { it.liked }) return plain
        return preferLiked(road, sites, near, input, chosen) ?: plain
    }

    /** The quickest plan. None arrives: as far as these networks go, away from the road only where nothing else is left. */
    private fun onlyLiked(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan {
        val furthest = drive(road, sites, input, chosen, FURTHER_KM)
        if (furthest.reachable && furthest.stops.isEmpty()) return furthest
        return StopSearch(road, input, thin(sites, 3.0), forced(chosen)).ends().minByOrNull { it.minutes }?.let { assemble(road, sites, input, it) } ?: furthest
    }

    /**
     * The preferred networks as far as possible: of all plans that take at most a tenth of the driving time
     * longer than the one without any preference ([SAVE_MIN] to [SAVE_MAX] minutes), the one with the least
     * energy from others. Null when that is no better than without a preference.
     */
    private fun preferLiked(road: Road, sites: List<Site>, near: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan? {
        val quick = drive(road, near.map { Site(it.at, false) }, input, chosen)
        if (!quick.reachable) return null
        val limit = quick.totalMin - road.minutes + (road.minutes * 0.1).coerceIn(SAVE_MIN, SAVE_MAX)
        val (liked, others) = sites.partition { it.liked }
        val useful = thin(liked, 2.0) + thin(others, 5.0)
        fun best(of: List<StopSearch.Way>): StopSearch.Way? {
            val least = of.minOfOrNull { it.foreignKwh } ?: return null
            return of.filter { it.foreignKwh <= least + SAME_KWH }.minByOrNull { it.minutes }
        }
        /** Of two ways the second only where it saves a whole stop at another network. */
        fun saving(a: StopSearch.Way?, b: StopSearch.Way?) = if (a == null || b != null && b.foreignStops < a.foreignStops) b else a
        fun search(short: Boolean) = StopSearch(road, input, useful, forced(chosen, sites), limit, short).ends()
        fun choose(ends: List<StopSearch.Way>) = saving(best(ends.filter { !it.more }), best(ends.filter { it.more }))
        val way = choose(search(false)).let { a ->
            if (a != null && a.foreignStops == 0 && !a.more) return@let a
            val ends = search(true)
            // More than the usual level only where a short stop at a preferred network does not save the other one.
            val usual = if (a?.more == true) best(ends.filter { !it.more && it.foreignStops <= a.foreignStops }) else null
            usual ?: saving(a, choose(ends))
        } ?: return null
        val names = sites.filter { it.liked }.mapTo(HashSet()) { it.at }
        val foreign = quick.stops.filter { it.at !in names }.sumOf { it.kwh }
        // As good without any preference: the plan everybody would get, with the preferred stations among the others.
        if (!way.more && way.foreignKwh >= foreign - SAME_KWH) return drive(road, near, input, quick.stops.mapIndexed { i, s -> i to s.at }.toMap())
        return assemble(road, sites, input, way)
    }

    /** The stops chosen by hand, in their order. */
    private fun forced(chosen: Map<Int, Candidate>, sites: List<Site>? = null): List<Site> =
        chosen.toSortedMap().values.map { c -> sites?.firstOrNull { it.at == c } ?: Site(c, sites == null) }

    /** The two best of each stretch of [km], next to the road and further away: enough to choose from, and quick. */
    private fun thin(sites: List<Site>, km: Double): List<Site> =
        sites.groupBy { (it.at.alongKm / km).toInt() to (it.at.detourKm <= NEAR_KM) }.values
            .flatMap { all -> all.sortedBy { it.at.detourKm / DETOUR_KMH * 60 + chargeMinutes(20.0, 80.0, 50.0, it.at.charger.maxKw) }.take(2) }

    /** The plan of a way found by [StopSearch], with the other stations for each stop. */
    private fun assemble(road: Road, sites: List<Site>, input: PlanInput, way: StopSearch.Way): TripPlan {
        val stops = mutableListOf<Stop>()
        var leg = Leg(road, input, stops)
        for (s in way.stops) {
            val kwh = (s.depart - s.arrive) / 100 * leg.cap
            // Beyond the usual level the car only charges to save a stop at another network, not to get to a preferred one.
            val usual = stops.lastOrNull()?.takeIf { it.more }?.let { Leg(road, input, stops.dropLast(1) + it.copy(departSoc = input.maxChargeSoc.toDouble())) }
            val ranked = rank(leg.eligible(sites).filter { !it.liked || usual == null || usual.fits(it.at) }, leg.pos, leg.far - leg.pos)
            stops += Stop(s.site.at, s.arrive, s.depart, chargeMinutes(s.arrive, s.depart, leg.cap, s.site.at.charger.maxKw), kwh, kwh * input.dcPrice, others(ranked, s.site.at), s.more)
            leg = Leg(road, input, stops)
        }
        return finish(road, stops, leg, true)
    }

    /**
     * Looks at all useful ways along [sites]: at which stations to stop, and up to which level. The first
     * stops are those in [forced], as far as the car gets to them. Charging goes up to [PlanInput.maxChargeSoc];
     * before the destination, and at another network before a preferred one, only as far as needed. Once, at the
     * last preferred station, it may be more, up to [MORE_SOC]. Ways that take more than [limit] minutes for
     * charging and the extra way are left out, and unless [short] those with a stop at a preferred network on
     * the way for a few percent.
     */
    private class StopSearch(private val road: Road, private val input: PlanInput, sites: List<Site>, private val forced: List<Site>, private val limit: Double = Double.MAX_VALUE, private val short: Boolean = true) {
        class At(val site: Site, val arrive: Double, val depart: Double, val more: Boolean)
        class Way(val stops: List<At>, val minutes: Double, val foreignKwh: Double, val more: Boolean) {
            val foreignStops = stops.count { !it.site.liked }
        }

        /** The car stands at [site] with [arrive] % and has not charged yet. Up to there: [minutes] and [foreignKwh]. */
        private class Here(val site: Site?, val arrive: Double, val before: Here?, val left: Double, val minutes: Double, val foreignKwh: Double, val more: Boolean, val count: Int)

        private val start = Leg(road, input, emptyList())
        private val cap = start.cap
        private val nodes = sites.sortedBy { it.at.alongKm }
        private val max = input.maxChargeSoc.toDouble()

        private fun pos(s: Site?) = s?.at?.alongKm ?: 0.0
        private fun off(s: Site?) = s?.let { start.socFor(it.at.detourKm / 2) } ?: 0.0

        /** From [h] on to [to], null for the destination; [needed] is what the road there takes (%). Null when it cannot be done. */
        private fun go(h: Here, to: Site?, needed: Double, force: Boolean = false): Here? {
            val least = needed + off(h.site) + off(to) + input.minArriveSoc
            val s = h.site
            if (s == null) return if (least > input.startSoc) null else Here(to, input.startSoc - spent(h, to), h, input.startSoc, 0.0, 0.0, false, 0)
            var more = false
            val goal = when {
                least <= max -> when {
                    to == null -> if (s.liked) minOf(least + SPARE_SOC, max) else least
                    !s.liked && to.liked -> minOf(least + SPARE_SOC, max)
                    else -> max
                }
                input.only || !s.liked || h.more || to?.liked == true || least > MORE_SOC -> return null
                else -> { more = true; if (to == null) minOf(least + SPARE_SOC, MORE_SOC) else least }
            }.coerceAtLeast(h.arrive)
            // Not worth a stop.
            if (!force && !short && s.liked && to != null && goal - h.arrive < PREFER_MIN_SOC) return null
            val minutes = h.minutes + s.at.detourKm / DETOUR_KMH * 60 + chargeMinutes(h.arrive, goal, cap, s.at.charger.maxKw)
            if (minutes > limit) return null
            val foreign = h.foreignKwh + if (s.liked) 0.0 else (goal - h.arrive) / 100 * cap
            return Here(to, goal - spent(h, to), h, goal, minutes, foreign, h.more || more, h.count + 1)
        }

        private fun spent(h: Here, to: Site?) = off(h.site) + off(to) + start.percent(start.way.between(pos(h.site), to?.at?.alongKm ?: road.km))

        private fun needed(from: Site?, to: Site?) = start.percent(start.way.needed(pos(from), to?.at?.alongKm ?: road.km))

        fun ends(): List<Way> {
            var first = listOf(Here(null, input.startSoc, null, 0.0, 0.0, 0.0, false, 0))
            for (f in forced) {
                val next = first.mapNotNull { go(it, f, needed(it.site, f), force = true) }
                if (next.isEmpty()) break
                first = next
            }
            val ends = mutableListOf<Here>()
            val open = HashMap<Site, MutableList<Here>>()
            fun on(from: List<Here>) {
                val site = from.firstOrNull()?.site ?: if (from.isEmpty()) return else null
                val toEnd = needed(site, null)
                from.forEach { h -> go(h, null, toEnd)?.let { ends += it } }
                val at = pos(site)
                val full = if (site == null) input.startSoc else maxOf(max, MORE_SOC, from.maxOf { it.arrive })
                for (n in nodes) {
                    if (n.at.alongKm <= at + 1) continue
                    val needed = needed(site, n)
                    if (needed > full - input.minArriveSoc) break
                    for (h in from) {
                        if (h.count >= MAX_STOPS || h.more && n.liked) continue
                        go(h, n, needed)?.let { open.getOrPut(n) { mutableListOf() } += it }
                    }
                }
            }
            on(first)
            for (n in nodes) open.remove(n)?.let { on(useful(it)) }
            return ends.map(::way)
        }

        /** Of the ways to one station those that are quicker or take less from other networks than any other, as if all charged to the same level. */
        private fun useful(all: List<Here>): List<Here> = all.groupBy { it.more }.values.flatMap { same ->
            class Rated(val h: Here, val minutes: Double, val foreign: Double)
            val rated = same.map { h ->
                val s = h.site!!; val to = maxOf(max, h.arrive)
                Rated(h, h.minutes + chargeMinutes(h.arrive, to, cap, s.at.charger.maxKw), h.foreignKwh + if (s.liked) 0.0 else (to - h.arrive) / 100 * cap)
            }.sortedWith(compareBy({ it.minutes }, { it.foreign }))
            var least = Double.MAX_VALUE
            rated.filter { r -> (r.foreign < least - 0.25).also { if (it) least = r.foreign } }.map { it.h }
        }

        private fun way(end: Here): Way {
            val stops = ArrayDeque<At>()
            var next = end
            while (true) {
                val h = next.before ?: break
                if (h.site != null) stops.addFirst(At(h.site, h.arrive, next.left, next.more && !h.more))
                next = h
            }
            return Way(stops, end.minutes, end.foreignKwh, end.more)
        }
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

    /** The car drives on until the battery asks for the next stop. Stations with more than the first extra way in [tiers] only count where there is no other. */
    private fun drive(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>, tiers: List<Double> = listOf(NEAR_KM)): TripPlan {
        val stops = mutableListOf<Stop>()
        var reachable = true
        var leg = Leg(road, input, stops)
        while (!leg.lasts()) {
            val inReach = leg.eligible(sites)
            val eligible = tiers.firstNotNullOfOrNull { km -> inReach.filter { it.at.detourKm <= km }.ifEmpty { null } }.orEmpty()
            if (eligible.isEmpty() || stops.size >= MAX_STOPS) { reachable = false; break }
            val ranked = rank(eligible, leg.pos, leg.far - leg.pos)
            val pick = chosen[stops.size]?.takeIf { leg.fits(it) } ?: ranked.first().at
            stops += stop(leg, road, input, pick, others(ranked, pick))
            leg = Leg(road, input, stops)
        }
        return finish(road, stops, leg, reachable)
    }

    private fun finish(road: Road, stops: List<Stop>, leg: Leg, reachable: Boolean): TripPlan {
        val extraKm = stops.sumOf { it.at.detourKm }
        val extraMin = stops.sumOf { it.at.detourKm / DETOUR_KMH * 60 + it.chargeMin }
        val arriveSoc = if (reachable) (leg.soc - leg.percent(leg.way.between(leg.pos, road.km))).coerceAtMost(100.0) else leg.soc
        return TripPlan(road, stops, road.km + extraKm, road.minutes, road.minutes + extraMin, arriveSoc, reachable, if (reachable) null else leg.far.coerceIn(0.0, road.km))
    }

    private fun stop(leg: Leg, road: Road, input: PlanInput, pick: Candidate, others: List<Candidate>): Stop {
        val arrive = leg.soc - leg.percent(leg.way.between(leg.pos, pick.alongKm)) - leg.socFor(pick.detourKm / 2)
        // Last stop: only as much as the rest of the way needs, plus 5 % on top of the reserve.
        val toEnd = leg.percent(leg.way.needed(pick.alongKm, road.km)) + leg.socFor(pick.detourKm / 2) + input.minArriveSoc + SPARE_SOC
        val target = (if (toEnd <= input.maxChargeSoc) toEnd else input.maxChargeSoc.toDouble()).coerceAtLeast(arrive)
        val kwh = (target - arrive) / 100 * leg.cap
        return Stop(pick, arrive, target, chargeMinutes(arrive, target, leg.cap, pick.charger.maxKw), kwh, kwh * input.dcPrice, others)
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

    /**
     * Minutes to charge a pack of [cap] kWh [from] one level [to] another (%), plus 5 minutes to plug in. Fast
     * chargers slow down as the battery fills: about 70 % of the station power (at most 100 kW), and little above 80 %.
     */
    fun chargeMinutes(from: Double, to: Double, cap: Double, stationKw: Double?): Int {
        val kw = ((stationKw ?: 50.0).coerceIn(22.0, 150.0)).coerceAtMost(100.0) * 0.7
        val slow = (to - maxOf(from, SLOW_SOC)).coerceAtLeast(0.0)
        val fast = (to - from).coerceAtLeast(0.0) - slow
        return ((fast / kw + slow / minOf(kw, SLOW_KW)) / 100 * cap * 60 + 5).toInt()
    }
}
