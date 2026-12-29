package app.plumen.domain

import app.plumen.db.Trip
import java.util.Locale
import kotlin.math.abs

/**
 * Whether a trip really ended at the place the car reported. A car that drove on from there has more kilometres than
 * the road to that place is long, see [TripEnds.unsure]. Kept are only the kilometres, never a place.
 */
object EndCheck {
    const val KEY = "end_check"
    /** So many trips are kept. */
    private const val KEEP = 400
    /** Not further apart than this, nor than this share of the way. */
    private const val NEAR_KM = 1.0
    private const val NEAR_SHARE = 0.05

    /**
     * [roadKm]: the length of the best way there, null when no road is known. Only this one counts: a way round can
     * by chance be as long as driving on was. [nearKm]: the way that comes closest to [drivenKm], only for a problem report.
     */
    data class Result(val startTs: Long, val endTs: Long, val drivenKm: Double, val roadKm: Double?, val nearKm: Double? = roadKm) {
        val arrived: Boolean get() = roadKm != null && fits(roadKm, drivenKm)
    }

    /** What to look up for a trip, and how far the car drove on it. */
    data class Question(val startTs: Long, val endTs: Long, val leg: DayPlan.Leg) {
        /** [roadsKm]: the best way first. */
        fun answer(roadsKm: List<Double>): Result {
            val driven = leg.km!!
            return Result(startTs, endTs, driven, roadsKm.firstOrNull(), roadsKm.minByOrNull { abs(it - driven) })
        }
    }

    fun fits(roadKm: Double, drivenKm: Double): Boolean = abs(roadKm - drivenKm) <= minOf(NEAR_KM, drivenKm * NEAR_SHARE) + 1e-6

    /**
     * The way of [t], one of the [saved] trips; null when an end of it is not known. [shown]: the same trips as shown, a start
     * filled in there is a sure one. The places are moved together as on the page of the day, so that a way is asked for only once.
     */
    fun question(saved: List<Trip>, shown: List<Trip>, t: Trip): Question? {
        val day = Stats.date(t.startTs)
        val own = shown.firstOrNull { it.id == t.id } ?: return null
        val stops = DayPlan.stops(shown.filter { Stats.date(it.startTs) == day }.sortedBy { it.startTs }.flatMap { DayPlan.stations(TripGroup(listOf(it))).filterNotNull() })
        val leg = DayPlan.legs(TripGroup(listOf(own)), stops).singleOrNull() ?: return null
        return Question(t.startTs, t.endTs, leg.copy(km = driven(saved, t)))
    }

    /** By the mileage; where the car did not name the start, from the end of the trip before, as the first kilometres are in no trip. */
    private fun driven(saved: List<Trip>, t: Trip): Double {
        val from = if (t.startLat != null && t.startLon != null) t.startOdo else saved.filter { it.startTs < t.startTs }.maxByOrNull { it.startTs }?.endOdo ?: t.startOdo
        return t.endOdo?.let { to -> from?.let { to - it } }?.takeIf { it > 0 } ?: t.distanceKm
    }

    /** Names a trip as it was looked at: one that went on later has another end. */
    fun key(t: Trip): String = "${t.startTs}-${t.endTs}"

    /** The trips that ended where the car said. */
    fun sure(results: List<Result>): Set<String> = results.filter { it.arrived }.map { "${it.startTs}-${it.endTs}" }.toSet()

    fun add(results: List<Result>, r: Result): List<Result> = (results.filter { it.startTs != r.startTs } + r).sortedBy { it.startTs }.takeLast(KEEP)

    fun encode(results: List<Result>): String = results.joinToString("\n") { "${it.startTs};${it.endTs};${km(it.drivenKm)};${it.roadKm?.let(::km).orEmpty()};${it.nearKm?.let(::km).orEmpty()}" }

    fun decode(s: String?): List<Result> = s.orEmpty().lines().mapNotNull { l ->
        val p = l.split(";")
        if (p.size != 5) null else Result(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null, p[2].toDoubleOrNull() ?: return@mapNotNull null, p[3].toDoubleOrNull(), p[4].toDoubleOrNull())
    }

    /** The newest [n], for a problem report: only kilometres. */
    fun summary(results: List<Result>, n: Int = 5): List<String> = results.sortedByDescending { it.startTs }.take(n).map {
        "driven ${km(it.drivenKm)} km · by road ${it.roadKm?.let(::km)?.plus(" km") ?: "no way known"}${it.nearKm?.let { n -> ", closest ${km(n)} km" }.orEmpty()} · note ${if (it.arrived) "no" else "yes"}"
    }

    private fun km(v: Double) = String.format(Locale.ROOT, "%.2f", v)
}
