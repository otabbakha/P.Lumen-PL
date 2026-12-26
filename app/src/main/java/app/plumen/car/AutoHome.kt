package app.plumen.car

import app.plumen.PLumenApp
import app.plumen.db.Trip
import app.plumen.domain.CarState
import app.plumen.domain.ChargeCalc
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
 * The last trip, or the one under way ([live]). [use] per 100 km, in kWh or with [fuel] in litres;
 * [about]: its energy was worked out from the battery level.
 */
internal data class AutoTrip(val km: Double, val cost: Double?, val use: Double?, val fuel: Boolean, val about: Boolean, val vs: Stats.VsUsual?, val live: Boolean = false) {
    companion object {
        /** Before that the consumption of a drive says nothing (km). */
        private const val USE_KM = 2.0

        /** The drive under way: worked out by P.Lumen, so everything is about. */
        fun live(t: Trip, history: List<Trip>, cost: Double?): AutoTrip =
            of(t, history.filter { it.startTs < t.startTs }, cost).let { if (t.distanceKm < USE_KM) it.copy(use = null, vs = null) else it }.copy(about = true, live = true)

        /** [history] with comparable energy. Only measured is compared with measured. */
        fun of(t: Trip, history: List<Trip>, cost: Double?): AutoTrip {
            val g = TripGroup(listOf(t))
            val vs = if (Stats.measured(t)) Stats.vsUsual(g, history.filter(Stats::measured))?.takeIf { !it.usual } else null
            return AutoTrip(t.distanceKm, cost, g.kwhPer100 ?: g.lPer100, g.kwhPer100 == null, g.kwhEstimated, vs)
        }
    }
}

/** Everything the start page and the charging page show in the car. */
internal data class AutoHome(
    val level: Double?, val rangeKm: Double?, val limit: Int, val charging: Boolean, val driving: Boolean,
    val kw: Double?, val fullAt: Long?, val updatedAt: Long?, val trip: AutoTrip?, val route: AutoRoute?,
    /** The drive under way; null in [onRoad] when its start is not known. */
    val run: AutoTrip? = null, val onRoad: Boolean = false,
) {
    /** Level on arrival at the next stop as planned; left out when the car has less than that by now. */
    val arrival: Double? get() = route?.nextSoc?.takeIf { level != null && it < level }

    companion object {
        val EMPTY = AutoHome(null, null, 0, false, false, null, null, null, null, null)

        suspend fun load(app: PLumenApp, s: VehicleStatus): AutoHome = withContext(Dispatchers.IO) {
            val repo = app.repository
            val id = repo.vehicleId
            val st = repo.settings.value
            val now = System.currentTimeMillis() / 1000
            suspend fun <T> part(block: suspend () -> T): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            val trips = part { repo.db.trips().since(id, now - 366 * 86400L) }.orEmpty()
            val history = part { repo.tripEnergy.first().comparable(trips) }.orEmpty()
            suspend fun cost(t: Trip) = Stats.summary(listOf(t), 1, repo.db.charges().all(id), Pricing.typical(st), st.fuelPrice).let { if (it.hasCost) it.cost else null }
            val trip = part { trips.filter { it.distanceKm > 0 }.maxByOrNull { it.startTs }?.let { AutoTrip.of(it, history, cost(it)) } }
            val run = part { repo.liveTrip() }?.takeIf { it.running(now) }
            val fuel = s.powertrain == Powertrain.COMBUSTION
            AutoHome(
                level = if (fuel) s.fuelLevel else s.soc, rangeKm = repo.rangeKm(s), limit = if (fuel) 0 else st.chargeLimit,
                charging = s.charging, driving = s.state(now) == CarState.DRIVING,
                kw = if (s.charging) part { ChargeCalc.runningKw(repo.db.charges().running(id), s, now) } else null,
                fullAt = s.reachAt(st.chargeLimit.takeIf { it > 0 } ?: 100), updatedAt = s.updatedAt ?: s.fetchedAt, trip = trip,
                run = part { run?.trip(s, id, repo.capacityKwh.takeIf { repo.levelUse.value.on })?.let { AutoTrip.live(it, history, cost(it)) } },
                onRoad = run != null && !s.charging,
                route = part { RouteStore(app).load(id, now)?.let { AutoRoute.of(it.planned, s.latitude, s.longitude) } },
            )
        }
    }
}
