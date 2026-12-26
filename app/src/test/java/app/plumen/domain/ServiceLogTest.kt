package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ServiceLogTest {
    private fun entry(id: String, date: String, vararg work: ServiceWork, years: Int = 0, changed: Long = 0) =
        ServiceEntry(id, date, 1000.0, work.map { it.name }, remindYears = years, changed = changed)

    @Test fun newestFirstAndOneOfEach() {
        val log = ServiceLog.put(ServiceLog.put(emptyList(), entry("a", "2026-05-01", ServiceWork.TYRES)), entry("b", "2026-06-01", ServiceWork.BRAKES))
        assertEquals(listOf("b", "a"), log.map { it.id })
        val changed = ServiceLog.put(log, entry("a", "2026-07-01", ServiceWork.TYRES))
        assertEquals(listOf("a", "b"), changed.map { it.id })
        assertEquals(changed, ServiceLog.decode(ServiceLog.encode(changed)))
        assertEquals(listOf("b"), ServiceLog.remove(changed, "a").map { it.id })
    }

    @Test fun aBackupTakesNothingAway() {
        val here = ServiceLog.encode(listOf(entry("new", "2026-07-01", ServiceWork.TYRES), entry("both", "2026-05-01", ServiceWork.BRAKES, changed = 20)))
        val old = ServiceLog.encode(listOf(entry("both", "2026-05-01", ServiceWork.OTHER, changed = 10), entry("gone", "2026-01-01", ServiceWork.REGULAR)))
        val both = ServiceLog.decode(ServiceLog.merge(here, old))
        assertEquals(listOf("new", "both", "gone"), both.map { it.id })
        assertEquals(listOf(ServiceWork.BRAKES), both[1].works)
        assertEquals(old, ServiceLog.encode(ServiceLog.decode(ServiceLog.merge(null, old))))
        assertEquals(here, ServiceLog.merge(here, "broken"))
        assertFalse(ServiceLog.readable("broken")); assertTrue(ServiceLog.readable(null))
    }

    @Test fun remindsOnceThirtyDaysBefore() {
        val e = entry("a", "2024-06-15", ServiceWork.BRAKES, ServiceWork.BRAKE_FLUID, years = 2)
        assertEquals(emptyList<ServiceEntry>(), ServiceLog.toRemind(listOf(e), LocalDate.parse("2026-05-15")))
        assertEquals(listOf(e), ServiceLog.toRemind(listOf(e), LocalDate.parse("2026-05-16")))
        assertEquals(listOf(e), ServiceLog.toRemind(listOf(e), LocalDate.parse("2026-08-01")))
        assertEquals(emptyList<ServiceEntry>(), ServiceLog.toRemind(listOf(e.copy(reminded = "2026-06-15")), LocalDate.parse("2026-06-01")))
        // Another interval is another day to remind of.
        assertEquals(1, ServiceLog.toRemind(listOf(e.copy(reminded = "2025-06-15")), LocalDate.parse("2026-06-01")).size)
        assertEquals(emptyList<ServiceEntry>(), ServiceLog.toRemind(listOf(e.copy(remindYears = 0)), LocalDate.parse("2026-06-01")))
    }

    @Test fun theSameWorkAgainEndsTheReminder() {
        val old = entry("a", "2024-06-15", ServiceWork.BRAKES, ServiceWork.BRAKE_FLUID, years = 2)
        val brakes = entry("b", "2025-02-01", ServiceWork.BRAKES)
        val fluid = entry("c", "2025-03-01", ServiceWork.BRAKE_FLUID)
        assertEquals(listOf(ServiceWork.BRAKE_FLUID), ServiceLog.open(old, listOf(old, brakes)))
        assertEquals(emptyList<ServiceWork>(), ServiceLog.open(old, listOf(old, brakes, fluid)))
        assertEquals(emptyList<ServiceEntry>(), ServiceLog.toRemind(listOf(old, brakes, fluid), LocalDate.parse("2026-06-10")))
        // An older entry says nothing about a newer one, and "Other" can be anything.
        assertEquals(listOf(ServiceWork.BRAKE_FLUID), ServiceLog.open(fluid.copy(remindYears = 1), listOf(old, brakes, fluid)))
        val other = entry("d", "2024-01-01", ServiceWork.OTHER, years = 1)
        assertEquals(listOf(ServiceWork.OTHER), ServiceLog.open(other, listOf(other, entry("e", "2024-05-01", ServiceWork.OTHER))))
    }

    @Test fun mileageOfAnEarlierDayComesFromTheTrips() {
        val today = LocalDate.parse("2026-03-20")
        fun trip(day: String, odo: Double?) = LocalDate.parse(day).atTime(12, 0).atZone(Stats.zone).toEpochSecond().let { Trip(vehicleId = "v", startTs = it - 600, endTs = it, distanceKm = 5.0, endOdo = odo) }
        val trips = listOf(trip("2026-03-01", 5000.0), trip("2026-03-10", 5400.0), trip("2026-03-11", null))
        assertEquals(ServiceLog.Mileage(5600.0, false), ServiceLog.mileageOn(today, today, 5600.0, trips))
        assertEquals(ServiceLog.Mileage(5400.0, true), ServiceLog.mileageOn(LocalDate.parse("2026-03-12"), today, 5600.0, trips))
        assertEquals(ServiceLog.Mileage(5000.0, true), ServiceLog.mileageOn(LocalDate.parse("2026-03-01"), today, 5600.0, trips))
        assertNull(ServiceLog.mileageOn(LocalDate.parse("2026-02-01"), today, 5600.0, trips))
    }

    @Test fun amounts() {
        assertEquals(189.0, ServiceLog.amount("189")!!, 0.0)
        assertEquals(189.5, ServiceLog.amount("189,50")!!, 0.0)
        assertEquals(1234.56, ServiceLog.amount("1.234,56")!!, 0.0)
        assertEquals(1234.0, ServiceLog.amount("1,234")!!, 0.0)
        assertEquals(12.0, ServiceLog.amount("12.")!!, 0.0)
        assertNull(ServiceLog.amount(",")); assertNull(ServiceLog.amount(""))
    }

    private val day = LocalDate.parse("2026-03-20")
    private fun step(f: ServiceReset.Found?, old: Pair<Double?, Double?>, new: Pair<Double?, Double?>) = ServiceReset.next(f, old.first, old.second, new.first, new.second, day, 20_000.0)

    @Test fun aCounterSetBackIsNoticedWithTheSecondReading() {
        val low = 600.0 to 12.0; val high = 25_000.0 to 365.0
        assertNull(step(null, 700.0 to 13.0, low))
        val seen = step(null, low, high)!!
        assertNull(ServiceReset.open(seen, emptyList()))
        val sure = step(seen, high, 24_990.0 to 365.0)!!
        assertEquals(ServiceReset.Found("2026-03-20", 20_000.0, confirmed = true), ServiceReset.open(sure, emptyList()))
        // An answer without values neither confirms nor ends it.
        assertEquals(seen, step(seen, high, null to null))
        assertNull(step(null, low, null to null))
        // It fell back: a wrong reading.
        assertNull(step(seen, high, low))
        // Stays, also after more readings, until it is answered.
        assertEquals(sure, step(sure, high, high))
        assertNull(ServiceReset.open(sure.copy(answered = true), emptyList()))
        assertNotNull(ServiceReset.open(sure, listOf(entry("a", "2025-03-01", ServiceWork.REGULAR), entry("b", "2026-03-19", ServiceWork.TYRES))))
        assertNull(ServiceReset.open(sure, listOf(entry("a", "2026-03-10", ServiceWork.REGULAR))))
        assertEquals(sure, ServiceReset.decode(ServiceReset.encode(sure)))
    }

    @Test fun smallOrHalfJumpsAreNoReset() {
        assertFalse(ServiceReset.jumped(600.0, 12.0, 2_000.0, 40.0))
        assertFalse(ServiceReset.jumped(600.0, 300.0, 25_000.0, 299.0))
        assertFalse(ServiceReset.jumped(0.0, 0.0, 12_000.0, 200.0))
        assertFalse(ServiceReset.jumped(null, null, 12_000.0, 200.0))
        assertTrue(ServiceReset.jumped(-300.0, -5.0, 25_000.0, 365.0))
        assertTrue(ServiceReset.jumped(null, 10.0, null, 365.0))
    }
}
