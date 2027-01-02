package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.db.Charge
import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All cars and trips here are made up: a battery of 50 kWh (reported as it is, factor 1), 100 km with 40 %. */
class TripProofTest {
    private val t0 = 1_700_000_000L
    private val now = t0 + 86400

    private fun trip(wh: Double, km: Double = 100.0) = Trip(
        id = 1, vehicleId = "car", startTs = t0, endTs = t0 + 3600, distanceKm = km, startOdo = 5000.0, endOdo = 5000.0 + km, kwh = wh / 1000, reportedWh = wh,
    )
    private fun p(min: Int, soc: Double, odo: Double?, charging: Boolean = false, load: Boolean = true) =
        SocPoint(t0 + min * 60L, soc, charging, odo = odo, load = if (load) BatteryLoad(soc * 500, 50_000.0, null, t0 + min * 60L) else null)

    /** Every 5 min on the road, from [from] %. */
    private fun road(from: Double = 90.0, minutes: IntProgression = 5..55 step 5) = minutes.map { p(it, from - 40.0 * it / 60, 5000 + 100.0 * it / 60) }
    private val parked = listOf(p(-30, 90.0, 5000.0)) + road() + p(70, 50.0, 5100.0)
    /** Charged until it drove off, with the wrong level of the charge in the report. */
    private val charged = listOf(p(-40, 30.0, 5000.0, charging = true), p(-5, 88.0, 5000.0, charging = true)) + road() + p(70, 50.0, 5100.0)

    private fun update(log: List<SocPoint>, t: Trip, charges: List<Charge> = emptyList(), since: Long = t0 - 9 * 86400) = TripProof.update(log, listOf(t), charges, 1.0, 50.0, since, now).singleOrNull()

    @Test fun `far too little is replaced and the report stays`() {
        val out = update(parked, trip(4000.0))!!
        assertEquals(20.0, out.kwh!!, 0.01); assertTrue(out.kwhEstimated); assertTrue(out.reportedOff)
        assertEquals("as reported", 4000.0, out.reportedWh!!, 0.0)
        assertEquals("far too much as well", 20.0, update(parked, trip(41_000.0))!!.kwh!!, 0.01)
        assertEquals(listOf("100.0 km · reported 4.0 kWh · from battery 20.0 kWh"), TripProof.summary(listOf(out), 1.0))
    }

    @Test fun `after charging the readings on the road count`() {
        assertEquals(20.0, update(charged, trip(4000.0))!!.kwh!!, 0.1)
        assertNull("charging again at the end, seen almost to there", update(charged.dropLast(1) + p(61, 52.0, 5100.0, charging = true), trip(19_500.0)))
        assertEquals(20.0, update(charged.dropLast(1) + p(61, 52.0, 5100.0, charging = true), trip(4000.0))!!.kwh!!, 0.5)
    }

    @Test fun `a trip that fits stays`() {
        assertNull(update(parked, trip(18_000.0))); assertNull(update(charged, trip(23_000.0)))
        // 25 % apart, but less than 2 kWh: a short trip with 10 %.
        val short = listOf(p(-30, 90.0, 5000.0), p(70, 80.0, 5030.0))
        assertNull(update(short, trip(3300.0, km = 30.0)))
        assertNotNull(update(short, trip(2900.0, km = 30.0)))
        assertNull("under 10 %", update(listOf(p(-30, 90.0, 5000.0), p(70, 82.0, 5030.0)), trip(500.0, km = 30.0)))
    }

    @Test fun `without good readings nothing changes`() {
        val t = trip(4000.0)
        assertNull("first reading on the road too late", update(charged.filter { it.charging || it.ts > t0 + 30 * 60 }, t))
        assertNull("none within an hour", update(parked.dropLast(1) + p(150, 50.0, 5100.0), t))
        assertNull("another trip is missing before", update(listOf(p(-30, 90.0, 4980.0)) + parked.drop(1), t))
        assertNull("and after", update(parked.dropLast(1) + p(70, 50.0, 5130.0), t))
        assertNull("no mileage at all", update(parked.map { it.copy(odo = null) }, t))
        assertNull(update(emptyList(), t))
    }

    @Test fun `charged on the way`() {
        val t = trip(4000.0)
        assertNull(update(parked.map { if (it.ts == t0 + 1800) it.copy(charging = true) else it }, t))
        assertNull("only the level tells", update(parked.map { if (it.ts >= t0 + 1800) it.copy(soc = it.soc + 20) else it }, t))
        assertNull("only the list of charges tells", update(parked, t, listOf(Charge(vehicleId = "car", startTs = t0 + 1500, endTs = t0 + 1900))))
    }

    @Test fun `percent when the energy is not reported`() {
        assertEquals(20.0, update(parked.map { it.copy(load = null) }, trip(4000.0))!!.kwh!!, 0.01)
        // The energy is an old one.
        assertEquals(20.0, update(parked.map { it.copy(load = it.load!!.copy(residualWh = 30_000.0, at = t0 - 9000)) }, trip(4000.0))!!.kwh!!, 0.01)
    }

    @Test fun `saved trips from before stay`() = assertNull(update(parked, trip(4000.0), since = t0 + 3601))

    @Test fun `saved trips only as a preview`() {
        val plan = TripProof.plan(parked, listOf(trip(4000.0)), emptyList(), 1.0, 50.0, since = t0 + 3601, now)!!
        val c = plan.months.single().changes.single()
        assertEquals(4.0, c.before.kwh!!, 0.0); assertEquals(20.0, c.after.kwh!!, 0.01); assertTrue(plan.proof)
        assertNull("fits", TripProof.plan(parked, listOf(trip(19_000.0)), emptyList(), 1.0, 50.0, t0 + 3601, now))
        assertNull("new ones are done by themselves", TripProof.plan(parked, listOf(trip(4000.0)), emptyList(), 1.0, 50.0, t0, now))
    }

    @Test fun `a later import does not bring the wrong value back`() {
        val off = update(parked, trip(4000.0))!!
        val fresh = trip(4000.0).copy(id = 0)
        assertNull(TripImporter.fillGaps(off.copy(startLat = 1.0, startLon = 1.0, endLat = 1.0, endLon = 1.0), fresh))
        assertEquals(false, TripImporter.hasGaps(off.copy(startLat = 1.0, startLon = 1.0, endLat = 1.0, endLon = 1.0)))
        assertEquals(false, TripImporter.hasGrown(off, fresh)); assertEquals(false, TripImporter.lacksFactor(off, fresh, 1.343))
        assertNull("stays as it is", update(parked, off))
        // Nor does the estimate for trips without a value.
        assertNull(SocLog.estimateAll(parked, listOf(off), 50.0)[1])
        // The history corrects itself: then its value counts again.
        val right = update(parked, LevelUse.noted(off, fresh.copy(reportedWh = 19_000.0))!!)!!
        assertEquals(19.0, right.kwh!!, 0.0); assertEquals(false, right.kwhEstimated); assertEquals(false, right.reportedOff)
        // The trip went on: what was known about its first part is gone.
        assertEquals(false, TripImporter.extend(off, trip(30_000.0, km = 150.0)).reportedOff)
    }

    @Test fun `one wrong trip says nothing about the car, many do`() {
        fun t(i: Int, wh: Double, off: Boolean) = Trip(id = i.toLong(), vehicleId = "car", startTs = t0 + i * 7200L, endTs = t0 + i * 7200L + 1800, distanceKm = 20.0, kwh = 5.0, kwhEstimated = off, reportedOff = off, reportedStartSoc = 80.0, reportedEndSoc = 70.0, reportedWh = wh)
        val one = List(24) { t(it, if (it == 3) 500.0 else 5000.0, it == 3) }
        assertEquals(23, LevelUse.check(one, 1.0, 50.0, true)!!.trips); assertEquals(1.0, LevelUse.check(one, 1.0, 50.0, true)!!.ratio, 1e-9)
        val many = List(24) { t(it, 2500.0, true) }
        assertEquals(0.5, LevelUse.check(many, 1.0, 50.0, true)!!.ratio, 1e-9)
    }

    @Test fun `a backup keeps the corrected value, an old one has no mark`() {
        val off = update(parked, trip(4000.0))!!
        assertEquals(off, AppJson.decodeFromString(Trip.serializer(), AppJson.encodeToString(Trip.serializer(), off)))
        val old = AppJson.decodeFromString(Trip.serializer(), """{"vehicleId":"car","startTs":1000,"endTs":2000,"distanceKm":12.5,"kwh":2.1}""")
        assertEquals(false, old.reportedOff); assertEquals(2.1, old.kwh!!, 0.0)
    }
}
