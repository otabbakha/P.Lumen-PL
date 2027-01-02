package app.plumen.domain

import app.plumen.data.AppSettings
import app.plumen.db.Charge
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The pages used to call the formulas themselves. For made-up cars of every kind the one place gives the same numbers. */
class EvaluationTest {
    private val now = 1_900_000_000L
    private val day = 86_400L

    private fun trips(factor: Double, from: Int, estimated: Boolean = false, source: String = "cloud") = (from until from + 20).map { i ->
        val km = 12.0 + i % 7 * 9; val kwh = km * (15 + i % 5) / 100 * factor
        Trip(id = i + 1L, vehicleId = "V", startTs = now - (60 - i) * day, endTs = now - (60 - i) * day + 3000, distanceKm = km, kwh = kwh, startSoc = 80.0,
            endSoc = 80 - Math.round(kwh / factor / 0.45).toDouble(), temp = 2.0 + i % 9, kwhEstimated = estimated, source = source, reportedStartSoc = 80.0, reportedEndSoc = 80 - Math.round(kwh / factor / 0.45).toDouble())
    }

    private val cars = mapOf(
        "measured trips" to Evaluation(trips(1.0, 0), TripEnergy(46.0, 0), 46.0),
        "older estimates before a new size" to Evaluation(trips(1.1, 0, estimated = true) + trips(1.0, 20), TripEnergy(44.0, now - 40 * day), 44.0),
        "only estimates" to Evaluation(trips(1.0, 0, estimated = true, source = "live"), TripEnergy(45.0, 0), 45.0),
        "size typed in" to Evaluation(trips(1.0, 0), TripEnergy(50.0, 0), 50.0, fixed = true),
        "trips that report too little" to Evaluation(trips(0.6, 0), TripEnergy(45.0, 0, byLevel = true), 45.0, fixed = true),
        "no size known" to Evaluation(trips(1.0, 0), TripEnergy(null, 0), null),
        "new car" to Evaluation(emptyList(), TripEnergy(46.0, 0), 46.0),
    )

    @Test fun sameNumbersAsBeforeForEveryCar() {
        for ((name, e) in cars) {
            val same = e.energy.comparable(e.trips)
            assertEquals(name, same, e.comparable)
            assertEquals(name, Stats.fullKwh(e.trips, now, e.capacityKwh, e.fixed), e.fullKwh(now))
            assertEquals(name, Stats.packNow(e.trips, now, e.capacityKwh), e.measuredKwh(now))
            for (t in listOf(null, -5.0, 6.0, 25.0)) {
                assertEquals(name, Stats.ownUse(same, e.capacityKwh, t, now + 1), e.use(t, now))
                assertEquals(name, Stats.ownRange(same, 63.0, e.capacityKwh, t, now)?.first, e.rangeKm(63.0, t, now))
            }
        }
        // The cars differ, so the comparison says something.
        assertEquals(4, listOf("measured trips", "size typed in", "trips that report too little", "new car").map { cars.getValue(it).fullKwh(now) to cars.getValue(it).rangeKm(63.0, 6.0, now) }.distinct().size)
        assertNull(Evaluation.NONE.rangeKm(63.0, 6.0, now))
    }

    @Test fun costsAsTheListOfTripsHasThem() {
        val list = trips(1.0, 0); val s = AppSettings(electricityPrice = 0.31, fuelPrice = 1.8)
        val charges = listOf(Charge(vehicleId = "V", startTs = now - 50 * day, endTs = now - 50 * day + 9000, pricePerKwh = 0.55))
        assertEquals(Stats.summary(list, 20, charges, Pricing.typical(s), 1.8), Evaluation.summary(list, 20, charges, s))
    }
}
