package app.plumen.export

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.domain.DayPlan.Point
import app.plumen.domain.MyPlace
import app.plumen.domain.PlaceKind
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TripsExportTest {
    private fun at(d: LocalDate, hour: Int) = d.atTime(hour, 0).atZone(Stats.zone).toEpochSecond()
    private fun trip(d: LocalDate, hour: Int, km: Double, kwh: Double? = km * 0.2, from: Point? = null, to: Point? = null, category: TripCategory = TripCategory.PRIVATE) =
        TripGroup(listOf(Trip(vehicleId = "v", startTs = at(d, hour), endTs = at(d, hour) + 1200, distanceKm = km, kwh = kwh,
            startLat = from?.lat, startLon = from?.lon, endLat = to?.lat, endLon = to?.lon, category = category)))
    private fun charge(d: LocalDate, kwh: Double, price: Double?) = Charge(vehicleId = "v", startTs = at(d, 1), endTs = at(d, 5), kwh = kwh, pricePerKwh = price)
    private val dec = LocalDate.of(2026, 12, 1)
    private val today = LocalDate.of(2026, 12, 24)

    // ---------------- addresses ----------------

    private fun north(m: Double) = Point(10.0 + m / 111_195, 20.0)
    private fun ask(asked: MutableList<Point>, answer: (Point) -> PlaceAnswer = { PlaceAnswer.Name("Town, Street") }): suspend (Point) -> PlaceAnswer = { asked += it; answer(it) }

    @Test fun nearPointsAreAskedOnce() = runBlocking {
        val g = listOf(trip(dec, 8, 5.0, from = north(0.0), to = north(1000.0)), trip(dec, 9, 5.0, from = north(1030.0), to = north(20.0)))
        val a = TripAddresses(g, emptyList()) { null }
        assertEquals(2, a.toAsk)
        val asked = mutableListOf<Point>()
        a.lookUp({ false }, {}, ask(asked) { PlaceAnswer.Name(if (it.lat < 10.005) "Town, First Street" else "Town, Second Street") })
        assertEquals(2, asked.size)
        assertEquals("First Street, Town" to "Second Street, Town", a.of(g[0]))
        assertEquals("Second Street, Town" to "First Street, Town", a.of(g[1]))
        assertEquals(2, a.added); assertEquals(0, a.missing)
    }

    @Test fun atMostSixtyNewestFirst() = runBlocking {
        val g = (0 until 80).map { trip(dec.plusDays(it.toLong() % 24), 8, 5.0, from = null, to = north(it * 500.0)) }
        val a = TripAddresses(g, emptyList()) { null }
        val asked = mutableListOf<Point>()
        a.lookUp({ false }, {}, ask(asked))
        assertEquals(60, asked.size)
        assertEquals(20, a.missing)
        val newest = g.maxBy { it.startTs }
        assertEquals(newest.trips.last().endLat, asked.first().lat)
        assertEquals(null, a.of(newest).first)
    }

    @Test fun knownNamesAndSavedPlacesAreNotAsked() {
        val home = MyPlace("h", PlaceKind.HOME, address = "Example Street 1", detail = "12345 Exampletown, Country", lat = 10.0, lon = 20.0)
        val g = listOf(trip(dec, 8, 5.0, from = north(100.0), to = north(3000.0)))
        val a = TripAddresses(g, listOf(home)) { if (it.lat > 10.01) "Town, Street" else null }
        assertEquals(0, a.toAsk)
        assertEquals("Example Street 1, 12345 Exampletown" to "Street, Town", a.of(g[0]))
    }

    @Test fun anUnsureDestinationHasNoStreet() {
        val g = listOf(trip(dec, 8, 50.0, from = north(100.0), to = north(3000.0)), trip(dec, 7, 50.0, from = north(100.0), to = north(3000.0)))
        val a = TripAddresses(g, emptyList(), { it === g[0] }) { "Town, Street" }
        assertEquals("Street, Town" to "≈ Town", a.of(g[0]))
        assertEquals("Street, Town" to "Street, Town", a.of(g[1]))
    }

    /** Saved without network, a place only has its position, which never goes into the file. */
    @Test fun aPositionIsNoAddress() {
        fun p(address: String, detail: String = "") = TripAddresses.ownAddress(MyPlace("x", PlaceKind.CUSTOM, "Mine", address, detail, 10.0, 20.0))
        assertNull(p("10.00000, 20.00000")); assertNull(p("-10.12345, -20.1")); assertNull(p(""))
        assertEquals("Street, Town", p("Town, Street"))
    }

    @Test fun stopsWhenRefusedAndWhenCancelled() = runBlocking {
        val g = (0 until 5).map { trip(dec.plusDays(it.toLong()), 8, 5.0, to = north(it * 500.0)) }
        val asked = mutableListOf<Point>()
        val a = TripAddresses(g, emptyList()) { null }
        a.lookUp({ false }, {}, ask(asked) { if (asked.size == 3) PlaceAnswer.Refused else PlaceAnswer.Name("Town, Street") })
        assertEquals(3, asked.size); assertTrue(a.broken); assertEquals(3, a.missing)
        asked.clear()
        val b = TripAddresses(g, emptyList()) { null }
        b.lookUp({ asked.size == 2 }, {}, ask(asked))
        assertEquals(2, asked.size); assertFalse(b.broken); assertEquals(3, b.missing)
    }

    // ---------------- CSV ----------------

    @Test fun csvStaysAsItWasWithoutAddresses() {
        val g = listOf(trip(dec, 8, 10.0, from = north(0.0), to = north(900.0)))
        assertEquals(
            "start;end;distance_km;kwh;kwh_per_100km;fuel_l;start_odometer;end_odometer;category;merged_trips;estimated\n" +
                "2026-12-01 08:00;2026-12-01 08:20;10.0;2.0;20.0;;;;private;1;no\n",
            Exporter.csv(g),
        )
    }

    @Test fun csvWithAddresses() {
        val lines = Exporter.csv(listOf(trip(dec, 8, 10.0))) { "=1+1, \"Town\"; x" to null }.lines()
        assertTrue(lines[0].startsWith("\uFEFFstart;end;")); assertTrue(lines[0].endsWith(";estimated;start_address;end_address"))
        assertTrue(lines[1].endsWith(";no;\"'=1+1, \"\"Town\"\"; x\";"))
        listOf("+1", "-1", "@x", " =1", "\t1").forEach { assertTrue(it, Exporter.quoted(it).startsWith("\"'")) }
        assertEquals("\"Straße 1, Ort\"", Exporter.quoted("Straße 1, Ort"))
    }

    // ---------------- figures ----------------

    @Test fun figuresAreThoseOfTheStatistics() {
        val g = listOf(trip(dec, 8, 10.0), trip(dec.plusDays(9), 8, 30.0, kwh = null), trip(dec.plusDays(9), 12, 40.0), trip(LocalDate.of(2026, 11, 30), 8, 99.0))
        val charges = listOf(charge(LocalDate.of(2026, 11, 20), 20.0, 0.2), charge(dec.plusDays(2), 10.0, 0.5), charge(dec.plusDays(3), 5.0, null))
        val r = TripsReport(ExportSpan.MONTH.pick(g, today), charges, ExportSpan.MONTH, today, null, 0.3, 1.7)
        assertEquals(Stats.period(g, charges, dec, dec.plusMonths(1), 0.3, 1.7), r.stats)
        assertEquals(r.stats.cost, r.weeks.flatMap { it.rows }.sumOf { it.cost ?: 0.0 }, 1e-9)
        assertEquals(listOf(49, 50), r.weeks.map { it.number })
        assertEquals(31, r.bars.size); assertEquals(70.0, r.bars[9].km, 1e-9); assertEquals(0.0, r.bars[1].km, 1e-9)
        assertEquals(15.0, r.charged!!.kwh, 1e-9); assertEquals(5.0, r.charged!!.cost!!, 1e-9)
        assertFalse(r.hasOdometer); assertFalse(r.hasBattery); assertFalse(r.hasTemp); assertFalse(r.hasFuel); assertTrue(r.hasKwh)
        assertNull(TripsReport(g, charges, ExportSpan.ALL, today, TripCategory.PRIVATE, 0.3, 1.7).charged)
    }

    @Test fun spans() {
        val g = listOf(trip(dec, 8, 1.0), trip(LocalDate.of(2026, 11, 30), 8, 2.0), trip(LocalDate.of(2025, 12, 31), 8, 3.0))
        assertEquals(listOf(1.0), ExportSpan.MONTH.pick(g, today).map { it.distanceKm })
        assertEquals(listOf(2.0), ExportSpan.LAST_MONTH.pick(g, today).map { it.distanceKm })
        assertEquals(listOf(1.0, 2.0), ExportSpan.YEAR.pick(g, today).map { it.distanceKm })
        val all = TripsReport(ExportSpan.ALL.pick(g, today), emptyList(), ExportSpan.ALL, today, null, 0.3, 1.7)
        assertFalse(all.daily); assertEquals(13, all.bars.size); assertEquals(3.0, all.bars.first().km, 1e-9); assertEquals(1.0, all.bars.last().km, 1e-9)
    }
}
