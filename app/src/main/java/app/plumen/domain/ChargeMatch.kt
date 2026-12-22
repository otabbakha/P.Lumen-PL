package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.evcc.EvccSession
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Matches home charges of older app versions with what evcc measured. The app never does that by
 * itself: this only works out what would change, for the user to look at and to choose from.
 */
object ChargeMatch {
    /**
     * One line of the preview. [before] is null for a session the app has no charge for. With a
     * price the user typed in, [after] keeps that price and [evccPrice] is the same charge with evcc's.
     * With a [doubt] the user has to tick the line.
     */
    data class Row(val before: Charge?, val after: Charge, val evccPrice: Charge? = null, val doubt: Doubt? = null)

    /** evcc knows only a [PART] of the charge, or measured much [MORE] than the app had. */
    enum class Doubt { PART, MORE }

    /** [rows] and [unmatched] (evcc knows nothing about them), newest first. */
    data class Plan(val rows: List<Row>, val unmatched: List<Charge>)

    /** A charge the user may choose to match: finished before the app calculated charges from readings and meter. */
    fun isOld(c: Charge, since: Long) = c.source == null && c.endTs != null && c.endTs <= since

    /**
     * [all]: every charge of the car, [atHome] tells where one was (null = not known). Sessions
     * without a charge are proposed from [from] (the first thing the app knows of this car) to
     * [since]; the regular import takes care of later ones.
     */
    fun plan(
        all: List<Charge>, sessions: List<EvccSession>, from: Long, since: Long, now: Long,
        atHome: (Charge) -> Boolean?, new: (EvccSession) -> Charge, priceAt: (Long) -> Double?,
    ): Plan {
        val charges = all.filter { it.kind == "charge" }
        // Fast charging and charges away from Home never come from evcc.
        val home = charges.filter { it.dc != true && atHome(it) != false }
        val own = ChargeCalc.ofThisCar(sessions.filter { it.kwh >= MIN_KWH }, home, now)
        val claimed = ChargeCalc.claim(own, home, now)
        val rows = mutableListOf<Row>()
        val unmatched = mutableListOf<Charge>()
        for (c in home) {
            if (!isOld(c, since)) continue
            val mine = claimed[c.id]
            if (mine == null) { unmatched += c; continue }
            val after = ChargeCalc.withSessions(c, mine, priceAt)
            val evcc = if (c.priceManual) ChargeCalc.withSessions(c.copy(priceManual = false), mine, priceAt).takeIf { it.meterPrice != null && !same(it, after) } else null
            if (!same(c, after)) rows += Row(c, after, evcc, doubt(c, mine))
        }
        val taken = claimed.values.flatten().toSet()
        own.filter { s -> s !in taken && s.start in from until since && charges.none { overlaps(it, s.start, s.end, now) } }
            .mapTo(rows) { Row(null, new(it)) }
        return Plan(rows.sortedByDescending { it.after.startTs }, unmatched.sortedByDescending { it.startTs })
    }

    /** Sessions that hardly fit the charge: less than half of its time, or an energy more than 30 % away from what the app had. */
    private fun doubt(c: Charge, sessions: List<EvccSession>): Doubt? {
        val end = c.endTs ?: return null
        val covered = sessions.sumOf { (min(it.end, end) - max(it.start, c.startTs)).coerceAtLeast(0) }
        val ratio = c.kwh?.takeIf { it > 0 }?.let { k -> sessions.sumOf { it.kwh } / k }
        return when {
            ratio != null && ratio < 0.7 || covered * 2 < end - c.startTs -> Doubt.PART
            ratio != null && ratio > 1.3 -> Doubt.MORE
            else -> null
        }
    }

    fun overlaps(c: Charge, start: Long, end: Long, now: Long) = min(end, c.endTs ?: now) > max(start, c.startTs)

    /** The user would see the same numbers. */
    private fun same(a: Charge, b: Charge) = near(a.kwh, b.kwh, 0.05) && near(a.cost, b.cost, 0.005)
    private fun near(a: Double?, b: Double?, by: Double) = if (a == null || b == null) a == b else abs(a - b) < by

    private const val MIN_KWH = 0.05
}
