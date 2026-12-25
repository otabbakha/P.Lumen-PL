package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceDueTest {
    private val now = 1_800_000_000L
    private fun trip(daysAgo: Int, km: Double) = (now - daysAgo * 86_400L).let { Trip(vehicleId = "v", startTs = it, endTs = it + 600, distanceKm = km) }

    @Test fun theDistanceComesFirst() {
        val d = ServiceDue.of(4820.0, 212.0, 35.0)!!
        assertTrue(d.kmFirst); assertFalse(d.overdue)
        assertEquals(4820.0, d.left, 1e-9)
    }

    @Test fun theDaysComeFirstForACarThatIsDrivenLittle() {
        val d = ServiceDue.of(4820.0, 212.0, 10.0)!!
        assertFalse(d.kmFirst)
        assertEquals(2120.0, d.left, 1e-9)
    }

    @Test fun oneValueIsEnough() {
        assertTrue(ServiceDue.of(4820.0, null, 35.0)!!.kmFirst)
        assertFalse(ServiceDue.of(null, 212.0, 35.0)!!.kmFirst)
        assertNull(ServiceDue.of(null, null, 35.0))
    }

    @Test fun whatIsOverdueComesFirst() {
        val km = ServiceDue.of(-300.0, 100.0, 35.0)!!
        assertTrue(km.kmFirst); assertTrue(km.overdue)
        val days = ServiceDue.of(8000.0, -3.0, 35.0)!!
        assertFalse(days.kmFirst); assertTrue(days.overdue)
    }

    @Test fun distancePerDayComesFromTheLastNinetyDays() {
        assertEquals(20.0, ServiceDue.kmPerDay(listOf(trip(200, 9000.0), trip(80, 900.0), trip(5, 900.0)), now), 1e-9)
        assertEquals(10.0, ServiceDue.kmPerDay(listOf(trip(20, 150.0), trip(1, 50.0)), now), 1e-9)
    }

    @Test fun withoutEnoughTripsATypicalDistanceCounts() {
        assertEquals(ServiceDue.TYPICAL_KM_PER_DAY, ServiceDue.kmPerDay(emptyList(), now), 1e-9)
        assertEquals(ServiceDue.TYPICAL_KM_PER_DAY, ServiceDue.kmPerDay(listOf(trip(3, 400.0)), now), 1e-9)
    }

    @Test fun onlyAnAnswerSaysThatNothingIsReported() {
        assertTrue(ServiceDue.notReported(true, null)); assertTrue(ServiceDue.notReported(true, ""))
        assertTrue(ServiceDue.notReported(false, "HTTP 404 · 40400"))
        assertFalse(ServiceDue.notReported(false, null))
        assertFalse(ServiceDue.notReported(true, "HTTP 503")); assertFalse(ServiceDue.notReported(true, "UnknownHostException"))
    }
}
