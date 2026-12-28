package app.plumen.route

import app.plumen.car.Charger
import app.plumen.car.Chargers
import app.plumen.car.Nearby

/**
 * A fast charger near the route: where along it (km from the start) and the extra way there and back (km),
 * estimated from how far off the road it is. [roadMin] is only set when the routing service was asked: the
 * extra minutes, and then [detourKm] is its answer too.
 */
@kotlinx.serialization.Serializable
data class Candidate(val charger: Charger, val alongKm: Double, val detourKm: Double, val roadMin: Double? = null) {
    /** The extra time for the way there and back, without charging. */
    val detourMin: Double get() = roadMin ?: (detourKm / DETOUR_KMH * 60)

    private companion object {
        /** Average speed for the extra way to a charger off the route. */
        const val DETOUR_KMH = 50.0
    }
}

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
)

/** What the user has paid for a kWh at a network: the [name] of the station there and its [operator] names. */
@kotlinx.serialization.Serializable
data class NetworkPrice(val name: String, val operator: String, val price: Double) {
    /** Whether [c] is of the same network, by its operator or as one of the [preferred] ones. */
    fun isAt(c: Charger, preferred: Set<String>): Boolean = Chargers.sameOperator(name, c.name) ||
        preferred.any { p -> setOf(p).let { Chargers.matches(operator, it) && Chargers.matches(c.operator, it) } }
}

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
    /** Average price at home, for what comes out of the battery; null: no costs are shown. */
    val homePrice: Double? = null,
    /** The mileage (km) that belongs to [startSoc]; null when the car did not say, or in a route saved by an older version. */
    val startOdo: Double? = null,
    /** Prices the user has entered for charges, the newest first. */
    val prices: List<NetworkPrice> = emptyList(),
    /** What a kWh costs at a network that is neither preferred nor among [prices]; null: [dcPrice]. */
    val otherPrice: Double? = null,
) {
    /** What a kWh costs at [c], as far as anybody can know. Without preferred networks the same everywhere. */
    fun price(c: Charger): Double = when {
        preferred.isEmpty() -> dcPrice
        else -> prices.firstOrNull { it.isAt(c, preferred) }?.price ?: if (Chargers.matches(c.operator, preferred)) dcPrice else otherPrice ?: dcPrice
    }
}

/**
 * Charging stops along a route: the plan that takes the least time for charging and the extra way, see
 * [StopSearch], always with [PlanInput.minArriveSoc] in reserve. Stations below [FAST_KW] or of unknown power
 * are a way out only, and places with several charge points are worth a few minutes. Others than the preferred
 * networks are used only where there is no way without them, see [preferOwn].
 * [chosen] replaces the automatic choice for a stop (index → station); the rest is planned again.
 */
object RoutePlanner {
    /** To plug in and start (minutes). */
    private const val PLUG_MIN = 5.0
    /** From this power (kW) a station is a good place for a stop. */
    const val FAST_KW = 100.0
    /** So many minutes a plan may take longer to do without a station below [FAST_KW] or of unknown power, on top of the longer charging. */
    private const val SLOW_MIN = 30.0
    /** Stations where nobody asked for the real way count as this much further than their distance to the road says (minutes). */
    private const val UNSURE_MIN = 3.0
    /** A long way to a station (minutes). */
    private const val FAR_MIN = 25.0
    /** From so many charge points on, one is likely to be free. */
    private const val MANY_POINTS = 4
    /** What that is worth (minutes). */
    private const val FEW_MIN = 5.0
    /** Preferred networks may make the whole trip a fifth of the driving time longer, within these limits (minutes). */
    private const val OWN_MIN = 20.0
    private const val OWN_MAX = 60.0
    /** A stop at another network counts as so much more energy from there (kWh): one long stop is better than two short ones. */
    private const val STOP_KWH = 10.0
    /** So many minutes longer a plan with slow stations of a preferred network may take for each stop it saves at another one. */
    private const val SLOW_SAVES_MIN = 30.0
    /** Two plans that differ by less from other networks (kWh) are the same; then time and money count. */
    private const val SAME_KWH = 2.0
    /** One euro (pound, …) more has to save at least so many minutes. */
    private const val MONEY_MIN = 5.0
    /** The highest level at a stop of a preferred network when that saves a stop (%). */
    const val MORE_SOC = 90.0
    /** On top of the reserve where only as much is charged as needed (%). */
    private const val SPARE_SOC = 5.0
    /** Above this level the car takes in at most [SLOW_KW]: an estimate for all cars. */
    private const val SLOW_SOC = 80.0
    private const val SLOW_KW = 25.0
    private const val MAX_STOPS = 12
    private const val ALTERNATIVES = 4
    /** One more percent in the battery on arrival at a stop counts as so many minutes. */
    private const val LATE_MIN = 0.02
    /** The extra way there and back to a station next to the road (km), about 2.5 km off it. */
    private const val NEAR_KM = 7.0

    /**
     * A station with what the choice needs: whether its network is one of the user's ([own]), and how far it gets the
     * car. [extra] is what a kWh costs at another network above the cheapest one of them.
     */
    private class Site(val at: Candidate, val own: Boolean, unsure: Boolean = false, val extra: Double = 0.0) {
        val gain = at.alongKm - at.detourKm / 2
        val fast = at.fast
        val many = (at.charger.points ?: 0) >= MANY_POINTS
        /** What a stop here costs besides its time (minutes). Something to eat or a toilet only decides between stations that are equal to the minute. */
        val malus = (if (unsure && at.roadMin == null) UNSURE_MIN else 0.0) + (if (fast) 0.0 else SLOW_MIN) + (if (many) 0.0 else FEW_MIN) +
            (if (Nearby.FOOD.isAt(at.charger) || Nearby.CAFE.isAt(at.charger)) 0.0 else 0.4) + (if (Nearby.TOILETS.isAt(at.charger)) 0.0 else 0.2)
    }

    private val Candidate.fast: Boolean get() = (charger.maxKw ?: 0.0) >= FAST_KW
    private fun Nearby.isAt(c: Charger) = c.near shr ordinal and 1 == 1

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
        // Once the real way to some is known, those are the safer choice.
        val unsure = candidates.any { it.roadMin != null }
        val sites = priced(candidates, input, unsure)
        val none = drive(road, emptyList(), input, emptyMap())
        if (none.reachable) return none
        val quick = quickest(road, sites, input, chosen)
            // Not to be reached at all: as far as it goes.
            ?: return drive(road, sites, input, chosen)
        val plain = assemble(road, sites, input, quick)
        return if (sites.none { it.own }) plain else preferOwn(road, sites, plain, input, chosen) ?: plain
    }

    private fun priced(candidates: List<Candidate>, input: PlanInput, unsure: Boolean): List<Site> {
        if (input.preferred.isEmpty()) return candidates.map { Site(it, false, unsure) }
        class Net(val own: Boolean, val price: Double)
        val nets = HashMap<Pair<String, String>, Net>()
        val all = candidates.map { c ->
            c to nets.getOrPut(c.charger.name to c.charger.operator) { Net(Chargers.matches(c.charger.operator, input.preferred), input.price(c.charger)) }
        }
        val least = all.filter { !it.second.own }.minOfOrNull { it.second.price } ?: 0.0
        return all.map { (c, n) -> Site(c, n.own, unsure, extra = if (n.own) 0.0 else n.price - least) }
    }

    /**
     * The stations whose real way there is worth asking for, [most] of them: the stops of the plan, and those that
     * would take their place if the way to them was long.
     */
    fun toAsk(road: Road, candidates: List<Candidate>, input: PlanInput, chosen: Map<Int, Candidate>, most: Int): List<Candidate> {
        val out = LinkedHashSet<Candidate>()
        while (out.size < most) {
            val far = candidates.map { if (it in out) it.copy(roadMin = FAR_MIN) else it }
            val next = plan(road, far, input, chosen).stops.map { it.at }.filter { it.roadMin == null }
            if (!out.addAll(next)) break
        }
        return out.take(most)
    }

    /**
     * What could take the place of [now] after the stops [before] it: of all stations the car gets to the best ones, the
     * best ones of the preferred networks, and the best ones of both with something to eat.
     */
    fun instead(road: Road, candidates: List<Candidate>, input: PlanInput, before: List<Stop>, now: Candidate): List<Candidate> {
        val leg = Leg(road, input, before)
        val all = rank(leg.eligible(priced(candidates, input, candidates.any { it.roadMin != null })), leg.pos, leg.far - leg.pos).filter { it.at != now }
        val food = all.filter { Nearby.FOOD.isAt(it.at.charger) }
        return listOf(all, all.filter { it.own }, food, food.filter { it.own }).flatMap { it.take(ALTERNATIVES) }.distinct().map { it.at }
    }

    /** The way that takes the least time, no matter which networks; null when the destination is out of reach. */
    private fun quickest(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): StopSearch.Way? {
        // To the search they are all the same.
        val unsure = sites.any { it.at.roadMin != null }
        val same = sites.map { Site(it.at, true, unsure) }
        fun of(some: List<Site>) = StopSearch(road, input, some, forced(chosen, same), Double.MAX_VALUE, slowToo = true, usual = true).ends().minByOrNull { it.score }
        return of(thin(same, 5.0)) ?: of(same)
    }

    /**
     * Other networks than the preferred ones only where there is no way without them: of all plans that take at most
     * a fifth of the driving time longer than the quickest ([OWN_MIN] to [OWN_MAX] minutes), those with the least energy
     * and the fewest stops there; of these the one with the fewest minutes, when a euro counts as [MONEY_MIN] of them.
     * First with the fast stations of the preferred networks. Their slow ones, and those of unknown power, only
     * where that saves a stop at another network and takes at most [SLOW_SAVES_MIN] minutes for it.
     */
    private fun preferOwn(road: Road, sites: List<Site>, quick: TripPlan, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan? {
        // What a stop chosen by hand takes longer is the user's wish. Usually [quick] has it already, but not when the car only gets there with more than the usual level.
        val there = quick.stops.mapTo(HashSet()) { it.at }
        val wish = chosen.values.filter { it !in there }.sumOf { it.detourMin + chargeTime(0.0, input.maxChargeSoc.toDouble(), input.capacityKwh, it.charger.maxKw) - chargeTime(0.0, input.maxChargeSoc.toDouble(), input.capacityKwh, FAST_KW) }
        val limit = quick.totalMin - road.minutes + (road.minutes * 0.2).coerceIn(OWN_MIN, OWN_MAX) + wish
        val (own, others) = sites.partition { it.own }
        val (fast, slow) = own.partition { it.fast }
        val useful = thin(fast, 2.0) + thin(slow, 2.0) + thin(others, 5.0)
        fun best(slowToo: Boolean): StopSearch.Way? {
            val ways = StopSearch(road, input, useful, forced(chosen, sites), limit, slowToo).ends()
            val least = ways.minOfOrNull { it.foreign } ?: return null
            return ways.filter { it.foreign <= least + SAME_KWH }.minByOrNull { it.score }
        }
        val a = best(slowToo = false)
        val b = if (a?.others == 0 || slow.isEmpty()) null else best(slowToo = true)
        val way = if (a == null || b != null && b.others < a.others && b.minutes <= a.minutes + SLOW_SAVES_MIN * (a.others - b.others)) b else a
        return way?.let { assemble(road, sites, input, it) }
    }

    /** The stops chosen by hand, in their order. */
    private fun forced(chosen: Map<Int, Candidate>, sites: List<Site>): List<Site> =
        chosen.toSortedMap().values.map { c -> sites.firstOrNull { it.at == c } ?: Site(c, false) }

    /** The two best of each stretch of [km], next to the road and further away: enough to choose from, and quick. */
    private fun thin(sites: List<Site>, km: Double): List<Site> =
        sites.groupBy { (it.at.alongKm / km).toInt() to (it.at.detourKm <= NEAR_KM) }.values
            .flatMap { all -> all.sortedBy { it.at.detourMin + it.malus + it.extra * 30 * MONEY_MIN + chargeTime(20.0, 80.0, 50.0, it.at.charger.maxKw) }.take(2) }

    /** The plan of a way found by [StopSearch], with the other stations for each stop. */
    private fun assemble(road: Road, sites: List<Site>, input: PlanInput, way: StopSearch.Way): TripPlan {
        val stops = mutableListOf<Stop>()
        var leg = Leg(road, input, stops)
        for (s in way.stops) {
            val kwh = (s.depart - s.arrive) / 100 * leg.cap
            val ranked = rank(leg.eligible(sites), leg.pos, leg.far - leg.pos)
            stops += Stop(s.site.at, s.arrive, s.depart, chargeMinutes(s.arrive, s.depart, leg.cap, s.site.at.charger.maxKw), kwh, kwh * input.price(s.site.at.charger), others(ranked, s.site.at), s.more)
            leg = Leg(road, input, stops)
        }
        return finish(road, stops, leg, true)
    }

    /**
     * Looks at all useful ways along [sites]: at which stations to stop, and up to which level. The first
     * stops are those in [forced], as far as the car gets to them. Charging goes up to [PlanInput.maxChargeSoc];
     * before the destination, and at another network before a preferred one, only as far as needed. At a preferred
     * station it may be more, up to [MORE_SOC], to get to a station further away. Ways that take more than [limit]
     * minutes for charging and the extra way are left out. With [slowToo] the slow stations of the
     * preferred networks count as such, too. With [usual] never more than [PlanInput.maxChargeSoc].
     */
    private class StopSearch(private val road: Road, private val input: PlanInput, sites: List<Site>, private val forced: List<Site>, private val limit: Double, private val slowToo: Boolean, private val usual: Boolean = false) {
        class At(val site: Site, val arrive: Double, val depart: Double, val more: Boolean)
        /** [score]: the minutes with what speaks against the stations and what they cost more, to compare ways with.
         * [foreign]: the energy from other networks (kWh), with [STOP_KWH] for each stop there. */
        class Way(val stops: List<At>, val minutes: Double, val score: Double, val foreign: Double) {
            /** Stops at networks that are not preferred. */
            val others = stops.count { !it.site.own }
        }

        /** The car stands at [site] with [arrive] % and has not charged yet. Up to there: [minutes], [score] and [foreign]; [more]: at the stop before, beyond the usual level. */
        private class Here(val site: Site?, val arrive: Double, val before: Here?, val left: Double, val minutes: Double, val score: Double, val foreign: Double, val more: Boolean, val count: Int)

        private val start = Leg(road, input, emptyList())
        private val cap = start.cap
        private val nodes = sites.sortedBy { it.at.alongKm }
        private val max = input.maxChargeSoc.toDouble()

        /** A station of a preferred network, and fast, unless the slow ones count as well. */
        private fun ours(s: Site) = s.own && (slowToo || s.fast)

        /** May charge beyond the usual level. A slow one chosen by hand always may: the stop chosen after it can depend on that. */
        private fun beyond(s: Site) = ours(s) || s.own && s in forced

        private fun pos(s: Site?) = s?.at?.alongKm ?: 0.0
        private fun off(s: Site?) = s?.let { start.socFor(it.at.detourKm / 2) } ?: 0.0

        /** From [h] on to [to], null for the destination; [needed] is what the road there takes (%). Null when it cannot be done. */
        private fun go(h: Here, to: Site?, needed: Double): Here? {
            val least = needed + off(h.site) + off(to) + input.minArriveSoc
            val s = h.site
            if (s == null) return if (least > input.startSoc) null else Here(to, input.startSoc - spent(h, to), h, input.startSoc, 0.0, 0.0, 0.0, false, 0)
            var more = false
            val goal = when {
                least <= max -> when {
                    to == null -> if (ours(s)) minOf(least + SPARE_SOC, max) else least
                    !ours(s) && ours(to) -> minOf(least + SPARE_SOC, max)
                    else -> max
                }
                usual || !beyond(s) || least > MORE_SOC -> return null
                else -> { more = true; if (to == null) minOf(least + SPARE_SOC, MORE_SOC) else least }
            }.coerceAtLeast(h.arrive)
            val minutes = h.minutes + s.at.detourMin + chargeMinutes(h.arrive, goal, cap, s.at.charger.maxKw)
            if (minutes > limit) return null
            // With an empty battery the car charges a little faster: of equal ways the one with later stops.
            val score = h.score + s.at.detourMin + chargeTime(h.arrive, goal, cap, s.at.charger.maxKw) + s.malus + h.arrive * LATE_MIN + money(s, h.arrive, goal) +
                // With less than the few percent to spare on arrival: as if they had been charged as well.
                (if (to == null) chargeTime(goal, maxOf(goal, least + SPARE_SOC), cap, FAST_KW) - PLUG_MIN else 0.0)
            return Here(to, goal - spent(h, to), h, goal, minutes, score, h.foreign + foreign(s, h.arrive, goal), more, h.count + 1)
        }

        /** What charging [from] one level [to] another at [s] takes from other networks. */
        private fun foreign(s: Site, from: Double, to: Double) = if (ours(s)) 0.0 else (to - from) / 100 * cap + STOP_KWH

        /** What it costs more than at the cheapest other network, in minutes. */
        private fun money(s: Site, from: Double, to: Double) = (to - from) / 100 * cap * s.extra * MONEY_MIN

        private fun spent(h: Here, to: Site?) = off(h.site) + off(to) + start.percent(start.way.between(pos(h.site), to?.at?.alongKm ?: road.km))

        private fun needed(from: Site?, to: Site?) = start.percent(start.way.needed(pos(from), to?.at?.alongKm ?: road.km))

        fun ends(): List<Way> {
            var first = listOf(Here(null, input.startSoc, null, 0.0, 0.0, 0.0, 0.0, false, 0))
            for (f in forced) {
                val next = first.mapNotNull { go(it, f, needed(it.site, f)) }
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
                        if (h.count >= MAX_STOPS) continue
                        go(h, n, needed)?.let { open.getOrPut(n) { mutableListOf() } += it }
                    }
                }
            }
            on(first)
            for (n in nodes) open.remove(n)?.let { on(useful(it)) }
            return ends.map(::way)
        }

        /** Of the ways to one station those that are better, quicker or take less from other networks than any other, as if all charged to the same level. */
        private fun useful(all: List<Here>): List<Here> {
            class Rated(val h: Here, val score: Double, val minutes: Double, val foreign: Double)
            val rated = all.map { h ->
                val s = h.site!!; val to = maxOf(max, h.arrive)
                val time = chargeTime(h.arrive, to, cap, s.at.charger.maxKw)
                Rated(h, h.score + time + h.arrive * LATE_MIN + money(s, h.arrive, to), h.minutes + time, h.foreign + foreign(s, h.arrive, to))
            }.sortedWith(compareBy({ it.score }, { it.foreign }))
            var least = Double.MAX_VALUE; var soonest = Double.MAX_VALUE
            return rated.filter { r -> (r.foreign < least - 0.25 || limit < Double.MAX_VALUE && r.minutes < soonest - 5).also { if (it) { least = minOf(least, r.foreign); soonest = minOf(soonest, r.minutes) } } }.map { it.h }
        }

        private fun way(end: Here): Way {
            val stops = ArrayDeque<At>()
            var next = end
            while (true) {
                val h = next.before ?: break
                if (h.site != null) stops.addFirst(At(h.site, h.arrive, next.left, next.more))
                next = h
            }
            return Way(stops, end.minutes, end.score, end.foreign)
        }
    }

    /** What the plan needs for the way, in % of the battery. */
    class Use(road: Road, input: PlanInput) {
        private val cap = input.capacityKwh.coerceAtLeast(10.0)
        private val cons = input.consumption.coerceIn(8.0, 40.0)
        private val way = energy(road, input)
        fun between(from: Double, to: Double) = way.between(from, to) / cap * 100
        fun needed(from: Double, to: Double) = way.needed(from, to) / cap * 100
        /** For [km] off the road. */
        fun extra(km: Double) = km * cons / cap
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

    /** The car drives on until the battery asks for the next stop: for when the destination is out of reach. */
    private fun drive(road: Road, sites: List<Site>, input: PlanInput, chosen: Map<Int, Candidate>): TripPlan {
        val stops = mutableListOf<Stop>()
        var reachable = true
        var leg = Leg(road, input, stops)
        while (!leg.lasts()) {
            val eligible = leg.eligible(sites)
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
        val extraMin = stops.sumOf { it.at.detourMin + it.chargeMin }
        val arriveSoc = if (reachable) (leg.soc - leg.percent(leg.way.between(leg.pos, road.km))).coerceAtMost(100.0) else leg.soc
        return TripPlan(road, stops, road.km + extraKm, road.minutes, road.minutes + extraMin, arriveSoc, reachable)
    }

    private fun stop(leg: Leg, road: Road, input: PlanInput, pick: Candidate, others: List<Candidate>): Stop {
        val arrive = leg.soc - leg.percent(leg.way.between(leg.pos, pick.alongKm)) - leg.socFor(pick.detourKm / 2)
        // Last stop: only as much as the rest of the way needs, plus 5 % on top of the reserve.
        val toEnd = leg.percent(leg.way.needed(pick.alongKm, road.km)) + leg.socFor(pick.detourKm / 2) + input.minArriveSoc + SPARE_SOC
        val target = (if (toEnd <= input.maxChargeSoc) toEnd else input.maxChargeSoc.toDouble()).coerceAtLeast(arrive)
        val kwh = (target - arrive) / 100 * leg.cap
        return Stop(pick, arrive, target, chargeMinutes(arrive, target, leg.cap, pick.charger.maxKw), kwh, kwh * input.price(pick.charger), others)
    }

    /** The best other stations. When neither they nor [pick] are of a preferred network, the furthest one that is comes last, even if it costs a stop more. */
    private fun others(ranked: List<Site>, pick: Candidate): List<Candidate> {
        val rest = ranked.filter { it.at != pick }
        val top = rest.take(ALTERNATIVES)
        val liked = if (top.any { it.own } || ranked.any { it.own && it.at == pick }) null else rest.filter { it.own }.maxByOrNull { it.gain }
        return (if (liked == null) top else top.take(ALTERNATIVES - 1) + liked).map { it.at }
    }

    /**
     * Best stations first: fast ones close to the road before all others, then those in the last half of the
     * reach, preferred networks, places with several charge points, the last quarter, and the furthest.
     */
    private fun rank(eligible: List<Site>, pos: Double, reach: Double): List<Site> {
        val late = pos + reach * 0.5
        val last = pos + reach * 0.75
        return eligible.sortedWith(
            compareByDescending<Site> { it.fast && it.at.detourKm <= NEAR_KM }
                .thenByDescending { it.at.alongKm >= late }
                .thenByDescending { it.own }
                .thenByDescending { it.many }
                .thenByDescending { it.at.alongKm >= last }
                .thenByDescending { it.gain },
        )
    }

    /**
     * Minutes to charge a pack of [cap] kWh [from] one level [to] another (%), plus 5 minutes to plug in. Fast
     * chargers slow down as the battery fills: about 70 % of the station power (at most 100 kW), and little above 80 %.
     */
    fun chargeMinutes(from: Double, to: Double, cap: Double, stationKw: Double?): Int = chargeTime(from, to, cap, stationKw).toInt()

    private fun chargeTime(from: Double, to: Double, cap: Double, stationKw: Double?): Double {
        val kw = ((stationKw ?: 50.0).coerceIn(22.0, 150.0)).coerceAtMost(100.0) * 0.7
        val slow = (to - maxOf(from, SLOW_SOC)).coerceAtLeast(0.0)
        val fast = (to - from).coerceAtLeast(0.0) - slow
        return ((fast / kw + slow / minOf(kw, SLOW_KW)) / 100 * cap * 60 + PLUG_MIN)
    }
}
