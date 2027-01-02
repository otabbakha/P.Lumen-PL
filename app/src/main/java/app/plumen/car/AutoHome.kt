package app.plumen.car

import app.plumen.PLumenApp
import app.plumen.db.Trip
import app.plumen.domain.ChargeCalc
import app.plumen.domain.ChargeSections
import app.plumen.domain.Powertrain
import app.plumen.domain.Pricing
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.domain.VehicleStatus
import app.plumen.ui.screens.RouteStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The last trip, or the one under way ([live]), with those before short stops as the trip list merges them. [use] per 100 km, in kWh or with [fuel] in litres;
 * [about]: its energy was worked out from the battery level. [kmh]: the average speed, only of a drive under way.
 */
internal data class AutoTrip(val km: Double, val cost: Double?, val use: Double?, val fuel: Boolean, val about: Boolean, val vs: Stats.VsUsual?, val live: Boolean = false, val kmh: Double? = null) {
    companion object {
        /** Before that the consumption of a drive says nothing (km). */
        private const val USE_KM = 2.0
        /** With more than this of the drive without a known energy, its cost and consumption would be too low (km). */
        private const val UNKNOWN_KM = 5.0

        /** The drive under way: worked out by P.Lumen, so everything is about. */
        fun live(ts: List<Trip>, history: List<Trip>, cost: Double?): AutoTrip =
            of(ts, history, cost).let {
                when {
                    ts.filter { t -> t.sumKwh == null && t.fuelL == null }.sumOf { t -> t.distanceKm } > UNKNOWN_KM -> it.copy(cost = null, use = null, vs = null)
                    it.km < USE_KM -> it.copy(use = null, vs = null)
                    else -> it
                }
            }.copy(about = true, live = true)

        /** [history] with comparable energy. Compared like in the trip list, so both show the same, also with a part worked out from the battery level. */
        fun of(ts: List<Trip>, history: List<Trip>, cost: Double?): AutoTrip {
            val g = TripGroup(ts)
            val vs = Stats.vsUsual(g, history)?.takeIf { !it.usual }
            return AutoTrip(ts.sumOf { it.distanceKm }, cost, g.kwhPer100 ?: g.lPer100, g.kwhPer100 == null, g.kwhEstimated, vs)
        }
    }
}

/** Everything the start page and the charging page show in the car. */
internal data class AutoHome(
    val level: Double?, val rangeKm: Double?, val limit: Int, val charging: Boolean,
    val kw: Double?, val fullAt: app.plumen.domain.ChargeAt?, val updatedAt: Long?, val trip: AutoTrip?, val route: AutoRoute?,
    /** The drive under way; null in [onRoad] when its start is not known. */
    val run: AutoTrip? = null, val onRoad: Boolean = false,
    /** The power of a fast charge under way by level; empty until there is enough for a line. */
    val curve: List<ChargeSections.Step> = emptyList(),
) {
    /** Level on arrival at the next stop; left out when the car has less than that by now. */
    val arrival: Double? get() = route?.nextSoc?.takeIf { level != null && it < level }

    companion object {
        val EMPTY = AutoHome(null, null, 0, false, null, null, null, null, null)

        suspend fun load(app: PLumenApp, s: VehicleStatus): AutoHome = withContext(Dispatchers.IO) {
            val repo = app.repository
            val id = repo.vehicleId
            val st = repo.settings.value
            val now = System.currentTimeMillis() / 1000
            suspend fun <T> part(block: suspend () -> T): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            val trips = part { repo.db.trips().since(id, now - 366 * 86400L) }.orEmpty()
            val history = part { repo.tripEnergy.first().comparable(trips) }.orEmpty()
            suspend fun cost(ts: List<Trip>) = Stats.summary(ts, 1, repo.db.charges().all(id), Pricing.typical(st), st.fuelPrice).let { if (it.hasCost) it.cost else null }
            val trip = part { Stats.merge(trips.filter { it.distanceKm > 0 }, st.mergePauseMinutes, repo.db.charges().all(id)).firstOrNull()?.trips?.let { AutoTrip.of(it, history, cost(it)) } }
            val run = part { repo.liveTrip() }?.takeIf { it.running(now) }
            val fuel = s.powertrain == Powertrain.COMBUSTION
            AutoHome(
                level = if (fuel) s.fuelLevel else s.soc, rangeKm = repo.rangeKm(s), limit = if (fuel) 0 else st.chargeLimit,
                charging = s.charging,
                kw = if (s.charging) part { ChargeCalc.runningKw(repo.db.charges().running(id), s, now) } else null,
                fullAt = s.reachAt(st.chargeLimit.takeIf { it > 0 } ?: 100, now), updatedAt = s.updatedAt ?: s.fetchedAt, trip = trip,
                run = part { run?.trips(s, id, repo.capacityKwh.takeIf { repo.levelUse.value.on })?.let { parts -> run.whole(parts, trips, st.mergePauseMinutes, repo.db.charges().all(id)) }?.let { AutoTrip.live(it, history, cost(it)).copy(kmh = run.kmh(it)) } },
                onRoad = run != null && !s.charging,
                route = part { RouteStore(app).load(id, now)?.let { AutoRoute.of(it.planned, s.latitude, s.longitude, repo.stopsDone(), s, now) } },
                curve = if (s.charging) part { repo.db.charges().running(id)?.let { repo.chargeCourse(it).steps } }.orEmpty() else emptyList(),
            )
        }
    }
}
