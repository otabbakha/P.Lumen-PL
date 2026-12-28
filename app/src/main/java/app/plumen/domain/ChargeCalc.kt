package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.evcc.EvccSession
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Everything a charge is made of, calculated from the car's own readings and, at Home, from the
 * wallbox meter (evcc). Pure functions; times are epoch seconds as the car reported them, never the
 * time at which the app happened to ask.
 */
object ChargeCalc {
    /** [Charge.source]: calculated from the battery level. */
    const val LEVEL = "level"
    /** [Charge.source]: energy, cost and time on the cable come from evcc. */
    const val EVCC = "evcc"

    /** A parked car this long after its last trip was hardly plugged in right at the end of it. */
    private const val PULL_BACK_SEC = 3 * 3600L
    /** Energy values this far from the level's time do not belong to it. */
    private const val FRESH_SEC = 600L

    // ---------------- when ----------------

    data class Window(val start: Long?, val end: Long?)

    /**
     * When energy went into the battery, from the readings [points] of one time on the cable: from
     * the first one that says "charging" or shows a higher level, to the first one after the last of
     * them. A level that had already risen when the car reported again is traced back with the speed
     * of the next readings. The end is null while the car still charges. A short "charging" that
     * brought nothing (when the cable goes in, or after a stop) does not count.
     */
    fun window(points: List<SocPoint>): Window {
        val p = points.sortedBy { it.ts }
        fun rises(i: Int) = i > 0 && p[i].soc > p[i - 1].soc
        /** The level goes up before the car stops charging, or it has not stopped yet. */
        fun brings(i: Int): Boolean {
            val end = (i..p.lastIndex).firstOrNull { !p[it].charging } ?: return true
            var from = i
            while (from > 0 && p[from - 1].charging) from--
            return p[end].soc > p[from].soc
        }
        val real = p.indices.filter { rises(it) || p[it].charging && brings(it) }.ifEmpty { p.indices.filter { p[it].charging } }
        val first = real.firstOrNull() ?: return Window(null, null)
        val last = real.last()
        val gain = if (first > 0) p[first].soc - p[first - 1].soc else 0.0
        val start = if (gain <= 0) p[first].ts else {
            val next = p.drop(first + 1).firstOrNull { it.soc > p[first].soc }
            val perSec = next?.let { (it.soc - p[first].soc) / (it.ts - p[first].ts) }
            max(p[first - 1].ts, if (perSec == null) p[first - 1].ts else p[first].ts - Math.round(gain / perSec))
        }
        val end = if (last < p.lastIndex && p[last].charging) p[last + 1].ts else if (p[last].charging) null else p[last].ts
        return Window(start, end)
    }

    /** More than an AC charge can bring (kW), with some room; and the same for fast charging. */
    private const val MAX_AC = 25.0
    private const val MAX_DC = 350.0

    /**
     * The readings (time, level) for the charge curve, without those that cannot be right: when a
     * level would have risen faster than the charger can, the one before was an old one sent again.
     */
    fun curve(samples: List<Pair<Long, Double>>, capacityKwh: Double?, dc: Boolean?): List<Pair<Long, Double>> {
        val out = mutableListOf<Pair<Long, Double>>()
        val max = if (dc == false) MAX_AC else MAX_DC
        for (s in samples.sortedBy { it.first }) {
            while (out.size > 1 && s.second > out.last().second &&
                (s.second - out.last().second) / 100 * (capacityKwh ?: 50.0) * 3600 / (s.first - out.last().first).coerceAtLeast(1) > max) out.removeAt(out.lastIndex)
            out += s
        }
        return out
    }

    /** Seconds in which energy went in, without [pauses] (see [ChargeSections]); null when unknown. Charges of older app versions only know the time on the cable. */
    fun seconds(c: Charge, now: Long, pauses: Long = 0): Long? {
        val from = if (c.source == null) c.startTs else c.chargeStartTs ?: return null
        val to = c.chargeEndTs.takeIf { c.source != null } ?: c.endTs ?: now
        return (to - from - pauses).takeIf { it > 0 }
    }

    /** Average power in kW while charging, without [pauses] (seconds), or null when it cannot be told yet. */
    fun averageKw(c: Charge, now: Long, pauses: Long = 0): Double? {
        val h = (seconds(c, now, pauses) ?: return null) / 3600.0
        val kwh = c.kwh ?: return null
        return if (h < 0.1 || kwh < 0.1) null else (kwh / h).takeIf { it in 0.5..350.0 }
    }

    /**
     * [averageKw] of the charge under way, as of the car's last level: the energy is only known up
     * to then, and counting on to [now] would make the power sink until the next report.
     */
    fun runningKw(c: Charge?, s: VehicleStatus, now: Long, pauses: Long = 0): Double? =
        if (c == null || !s.charging) null else averageKw(c, minOf(now, s.levelAt ?: now), pauses)

    /**
     * Fits the time on the cable between the [trips] around it: it begins at the earliest at the end
     * of the trip before and ends at the latest at the start of the next one. When the car did not
     * move since the trip before, has the same level and never reported in between, it was plugged in
     * at the end of that trip and only told the app later.
     */
    fun fit(c: Charge, trips: List<Trip>, log: List<SocPoint>): Charge {
        val before = trips.filter { it.startTs < c.startTs }.maxByOrNull { it.startTs }
        var start = c.startTs
        if (before != null && c.source != EVCC) {
            val between = log.filter { it.ts > before.endTs + SocLog.END_TOLERANCE_SEC && it.ts < c.startTs }
            val arrived = before.endSoc ?: log.lastOrNull { it.ts in before.startTs + 1..before.endTs + SocLog.END_TOLERANCE_SEC }?.soc
            val sameLevel = arrived == null || c.socStart == null || abs(arrived - c.socStart) <= 1
            val sameKm = before.endOdo != null && c.odometerKm != null && abs(before.endOdo - c.odometerKm) <= SocLog.ODO_TOLERANCE_KM
            if (before.endTs > start) start = before.endTs
            else if (sameKm && sameLevel && between.isEmpty() && start - before.endTs <= PULL_BACK_SEC) start = before.endTs
        }
        c.chargeStartTs?.let { start = min(start, it) }
        val end = c.endTs?.let { e ->
            max(start, trips.filter { it.startTs in max(c.startTs, c.chargeEndTs ?: c.startTs) + 1 until e }.minOfOrNull { it.startTs } ?: e)
        }
        val chargeEnd = c.chargeEndTs?.let { e -> end?.let { min(e, it) } ?: e }
        return c.copy(startTs = start, endTs = end, chargeEndTs = chargeEnd)
    }

    /**
     * The car's last reading before a charge whose first reading, at [at], already has a higher level [soc]:
     * the charge began in between. Null when the car was driven since (mileage [odo]), when that is not known,
     * or when the reading is too old. A parked car often reports its level without the mileage; then the last
     * one before counts, for a mileage never falls: if it is still the same, the car stood all the time.
     */
    fun arrived(log: List<SocPoint>, at: Long, soc: Double?, odo: Double?): SocPoint? {
        val last = log.lastOrNull { it.ts < at } ?: return null
        if (last.charging || soc == null || last.soc >= soc || at - last.ts > PULL_BACK_SEC || odo == null) return null
        val stood = last.odo ?: log.lastOrNull { it.ts < at && it.odo != null }?.odo ?: return null
        return last.takeIf { abs(stood - odo) <= SocLog.ODO_TOLERANCE_KM }
    }

    /** The readings of [c], with the one before when its level is where the charge starts, see [arrived]. */
    fun readings(log: List<SocPoint>, c: Charge): List<SocPoint> {
        val own = log.filter { it.ts in c.startTs..(c.endTs ?: Long.MAX_VALUE) }
        val first = own.firstOrNull() ?: return own
        val before = arrived(log, first.ts, first.soc, c.odometerKm)?.takeIf { c.socStart != null && abs(it.soc - c.socStart) < 0.1 }
        return listOfNotNull(before) + own
    }

    /**
     * When the running charge began, from its readings [points]: [Window.start], but [known] while the level
     * has not risen since the first reading. Then the speed is not known yet, and it began somewhere in between.
     */
    fun startSoFar(points: List<SocPoint>, charging: Boolean, known: Long?): Long? {
        val start = window(points).start
        val waiting = charging && points.size > 1 && points[1].soc > points[0].soc && points.drop(1).all { it.soc <= points[1].soc }
        return if (waiting) known ?: start else start ?: known
    }

    /**
     * A finished charge [c] that only began with its first reading, at [firstAt], completed with the reading
     * before; null when there is none, or when the wallbox measured it. [log] are the readings of the time.
     */
    fun completed(c: Charge, firstAt: Long, log: List<SocPoint>, factor: Double, usableKwh: Double?): Pair<Charge, List<SocPoint>>? {
        if (c.kind != "charge" || c.source != LEVEL || c.meterKwh != null || c.endTs == null || c.provisional) return null
        val before = arrived(log, firstAt, c.socStart, c.odometerKm) ?: return null
        val points = listOf(before) + log.filter { it.ts in firstAt..c.endTs }
        if (points.size < 2) return null
        val kwh = batteryKwh(points, before.soc, c.socEnd, factor, usableKwh)?.takeIf { it > (c.kwh ?: 0.0) } ?: return null
        val start = window(points).start ?: before.ts
        return c.copy(startTs = min(c.startTs, start), socStart = before.soc, chargeStartTs = min(c.chargeStartTs ?: start, start), batteryKwh = kwh, kwh = kwh) to points
    }

    // ---------------- energy ----------------

    private fun fresh(p: SocPoint): Double? = p.load?.takeIf { it.at == null || abs(it.at - p.ts) <= FRESH_SEC }?.residualWh

    /** What the battery really holds when full, worked out from one reading: energy left ÷ level. */
    data class Usable(val kwh: Double, val at: Long, val leftKwh: Double, val level: Double)

    /** From one reading; null below 30 %, where rounding of the level weighs too much. */
    fun usable(p: SocPoint, factor: Double): Usable? {
        val left = (fresh(p) ?: return null) / 1000 * factor
        return if (p.soc < 30 || left <= 0) null else Usable(left / p.soc * 100, p.ts, left, p.soc)
    }

    /** The middle one of the newest readings (its own energy and level explain it). Null without enough of them. */
    fun usable(log: List<SocPoint>, factor: Double, nominalKwh: Double?): Usable? {
        val all = log.mapNotNull { usable(it, factor) }.filter { nominalKwh == null || it.kwh in nominalKwh * 0.5..nominalKwh * 1.1 }.takeLast(15)
        return if (all.size < 3) null else all.sortedBy { it.kwh }[all.size / 2]
    }

    /**
     * Energy that went into the battery (kWh): the difference of the energy the car reports, when it
     * has a value at both ends that fits the level, otherwise the rise of the level × [usableKwh].
     */
    fun batteryKwh(points: List<SocPoint>, socStart: Double?, socEnd: Double?, factor: Double, usableKwh: Double?): Double? {
        if (socStart == null || socEnd == null) return null
        val byLevel = usableKwh?.let { (socEnd - socStart).coerceAtLeast(0.0) / 100 * it }
        val withLoad = points.sortedBy { it.ts }.filter { fresh(it) != null }
        val a = withLoad.firstOrNull()?.takeIf { abs(it.soc - socStart) < 1 }
        val b = withLoad.lastOrNull { abs(it.soc - socEnd) < 1 }
        if (a != null && b != null && b.ts > a.ts) {
            val kwh = (fresh(b)!! - fresh(a)!!) / 1000 * factor
            if (kwh > 0 && (byLevel == null || byLevel > 0 && kwh / byLevel in 0.6..1.5)) return kwh
        }
        return byLevel
    }

    // ---------------- price ----------------

    /** [kwh] bought at [price] (€/kWh). */
    data class Part(val kwh: Double, val price: Double)

    fun average(parts: List<Part>): Double? {
        val kwh = parts.sumOf { it.kwh }
        return if (kwh > 0) parts.sumOf { it.kwh * it.price } / kwh else parts.firstOrNull()?.price
    }

    private fun key(price: Double) = Math.round(price * 10_000)

    /**
     * [kwh] divided among the prices at which it went in between [from] and [to]: the rise of the
     * level between two readings counts evenly over that time, everything outside the charging time
     * not at all. Without a rise the energy is spread evenly.
     * Known limit: with only a few readings a price change between two of them is placed by time, not by the
     * real power, so without a meter the price can be several cents off.
     */
    fun parts(points: List<SocPoint>, from: Long, to: Long, kwh: Double, priceAt: (Long) -> Double): List<Part> {
        if (to <= from) return listOf(Part(kwh, priceAt(from)))
        val rises = points.sortedBy { it.ts }.zipWithNext().mapNotNull { (a, b) ->
            val s = max(a.ts, from); val e = min(b.ts, to)
            if (b.soc > a.soc && e > s) Triple(s, e, b.soc - a.soc) else null
        }.ifEmpty { listOf(Triple(from, to, 1.0)) }
        val total = rises.sumOf { it.third }
        val weight = LinkedHashMap<Long, Double>()
        rises.forEach { (s, e, gain) ->
            var t = s
            while (t < e) {
                val next = min(e, t - Math.floorMod(t, 60L) + 60)
                weight.merge(key(priceAt(t)), gain / total * (next - t) / (e - s), { a, b -> a + b })
                t = next
            }
        }
        return weight.map { (k, w) -> Part(kwh * w, k / 10_000.0) }
    }

    /**
     * How a metered charge splits between the two [prices] of its time, so that the energy and the
     * cost are exactly those of the meter. Empty when that cannot be told (three or more prices, or
     * a cost that lies outside them, such as with own solar power).
     */
    fun shares(kwh: Double, cost: Double, prices: Collection<Double>): List<Part> {
        val p = prices.associateBy(::key).values.sorted()
        if (kwh <= 0) return emptyList()
        val avg = cost / kwh
        p.firstOrNull { abs(it - avg) < 0.0005 }?.let { return listOf(Part(kwh, it)) }
        if (p.size != 2 || avg <= p[0] || avg >= p[1]) return emptyList()
        val high = (cost - p[0] * kwh) / (p[1] - p[0])
        return listOf(Part(kwh - high, p[0]), Part(high, p[1]))
    }

    fun encode(parts: List<Part>): String? =
        parts.takeIf { it.isNotEmpty() }?.joinToString(";") { String.format(Locale.US, "%.3f:%.4f", it.kwh, it.price) }

    fun decode(s: String?): List<Part> = s.orEmpty().split(';').mapNotNull { e ->
        Part(e.substringBefore(':').toDoubleOrNull() ?: return@mapNotNull null, e.substringAfter(':', "").toDoubleOrNull() ?: return@mapNotNull null)
    }

    /** Price at [ts] from the [slots] evcc announced; a time without one takes that of the same clock time on the nearest known day. */
    fun slotPrice(slots: List<SpotSlot>, ts: Long): Double? {
        fun at(t: Long) = slots.firstOrNull { t >= it.start && t < it.end }?.eurPerKwh
        at(ts)?.let { return it }
        for (d in 1..7) (at(ts - d * 86400L) ?: at(ts + d * 86400L))?.let { return it }
        return null
    }

    /** [new] slots replace the old ones of the same time; kept for 8 days, equal neighbours joined. */
    fun mergeSlots(old: List<SpotSlot>, new: List<SpotSlot>, now: Long): List<SpotSlot> {
        if (new.isEmpty()) return old
        val from = new.minOf { it.start }
        val out = mutableListOf<SpotSlot>()
        (old.filter { it.end <= from } + old.filter { it.start < from && it.end > from }.map { it.copy(end = from) } + new)
            .filter { it.end > now - 8 * 86400 }.sortedBy { it.start }.forEach { s ->
                val l = out.lastOrNull()
                if (l != null && l.end == s.start && key(l.eurPerKwh) == key(s.eurPerKwh)) out[out.lastIndex] = l.copy(end = s.end) else out += s
            }
        return out
    }

    // ---------------- evcc ----------------

    private fun overlap(s: EvccSession, c: Charge, now: Long) = min(s.end, c.endTs ?: now) - max(s.start, c.startTs)

    /** Added from evcc alone: the app saw no level for it. */
    fun onlyEvcc(c: Charge) = c.source == EVCC && c.socStart == null && c.socEnd == null

    /**
     * The [sessions] that belong to this car. evcc may charge several cars: then those with the
     * name that fits the charges the app saw itself; none when nothing fits yet.
     */
    fun ofThisCar(sessions: List<EvccSession>, charges: List<Charge>, now: Long): List<EvccSession> {
        if (sessions.map { it.vehicle }.distinct().size < 2) return sessions
        val seen = charges.filterNot(::onlyEvcc)
        val name = sessions.groupBy { it.vehicle }.mapValues { (_, l) -> l.sumOf { s -> seen.maxOfOrNull { overlap(s, it, now) }?.coerceAtLeast(0) ?: 0L } }
            .filterValues { it > 0 }.maxByOrNull { it.value }?.key ?: return emptyList()
        return sessions.filter { it.vehicle == name }
    }

    /** Each session goes to the one charge it shares the most time with; charges with a level come first. */
    fun claim(sessions: List<EvccSession>, charges: List<Charge>, now: Long): Map<Long, List<EvccSession>> =
        sessions.mapNotNull { s ->
            fun best(l: List<Charge>) = l.filter { overlap(s, it, now) > 0 }.maxByOrNull { overlap(s, it, now) }
            (best(charges.filterNot(::onlyEvcc)) ?: best(charges.filter(::onlyEvcc)))?.let { it.id to s }
        }.groupBy({ it.first }, { it.second })

    /** [c] with the energy, cost and time on the cable of its evcc [sessions]; the levels stay the car's. [priceAt] only explains the average. */
    fun withSessions(c: Charge, sessions: List<EvccSession>, priceAt: (Long) -> Double?): Charge {
        val kwh = sessions.sumOf { it.kwh }
        if (kwh <= 0) return c
        val costs = sessions.map { it.price ?: it.pricePerKwh?.let { p -> p * it.kwh } }
        val cost = if (costs.any { it == null }) null else costs.sumOf { it!! }
        val per = cost?.let { it / kwh }
        val from = sessions.minOf { it.start }; val to = sessions.maxOf { it.end }
        val prices = sessions.flatMap { s -> (s.start until s.end step 300L).mapNotNull(priceAt) }
        val start = min(from, c.chargeStartTs ?: from)
        return c.copy(
            startTs = start,
            endTs = c.endTs?.let { max(it, to) },
            chargeEndTs = if (c.chargeStartTs != null && to > c.chargeStartTs) min(c.chargeEndTs ?: to, to) else c.chargeEndTs,
            meterKwh = kwh, kwh = kwh, meterPrice = per,
            pricePerKwh = if (c.priceManual) c.pricePerKwh else per ?: c.pricePerKwh,
            priceParts = if (c.priceManual || cost == null) null else encode(shares(kwh, cost, prices)),
            // More in the battery than came out of the wallbox is impossible: better no value than a wrong one.
            batteryKwh = c.batteryKwh?.takeIf { it <= kwh },
            source = EVCC, provisional = false,
        )
    }

    /** A home charge the app has not seen itself. */
    fun fromSession(s: EvccSession, vehicleId: String, home: MyPlace?, priceAt: (Long) -> Double?): Charge =
        withSessions(Charge(vehicleId = vehicleId, startTs = s.start, endTs = s.end, latitude = home?.lat, longitude = home?.lon, dc = false), listOf(s), priceAt)
}
