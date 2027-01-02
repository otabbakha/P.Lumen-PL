package app.plumen.domain

import app.plumen.domain.ReadingCheck.What
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All values here are made up. */
class ReadingCheckTest {
    private val t0 = 1_700_000_000L
    private fun s(min: Int, odo: Double?, lat: Double? = 50.0, lon: Double? = 10.0, temp: Double? = 12.0) =
        VehicleStatus(fetchedAt = t0 + min * 60, updatedAt = t0 + min * 60, odometerKm = odo, odometerAt = t0 + min * 60, latitude = lat, longitude = lon, altitude = 300.0, outsideTemp = temp)

    @Test fun `a mileage that cannot be true waits for a second report`() {
        val prev = s(0, 20_000.0)
        for (wrong in listOf(0.0, 19_000.0, 20_500.0)) {
            val r = ReadingCheck.clean(s(10, wrong), prev, null)
            assertEquals("$wrong", 20_000.0, r.status.odometerKm!!, 0.0); assertEquals(setOf(What.MILEAGE), r.held); assertEquals(prev.odometerAt, r.status.odometerAt)
            // The same report again changes nothing, and the right value is back at once.
            assertEquals(r.odo, ReadingCheck.clean(s(10, wrong), prev, r.odo).odo)
            assertEquals(emptySet<What>(), ReadingCheck.clean(s(20, 20_005.0), prev, r.odo).held)
            // Said again later; 0 is never a mileage.
            assertEquals(if (wrong == 0.0) 20_000.0 else wrong, ReadingCheck.clean(s(20, wrong), r.status, r.odo).status.odometerKm!!, 0.0)
            assertEquals(r.odo, ReadingCheck.odo(r.odo!!.encode()))
        }
    }

    @Test fun `real driving counts`() {
        val prev = s(0, 20_000.0)
        for ((min, odo) in listOf(1 to 20_002.0, 60 to 20_130.0, 600 to 20_900.0, 5 to 19_999.8, 0 to 20_000.0)) assertEquals(emptySet<What>(), ReadingCheck.clean(s(min, odo), prev, null).held)
        assertEquals(20_000.0, ReadingCheck.clean(s(0, 20_000.0), null, null).status.odometerKm!!, 0.0)
        assertNull(ReadingCheck.clean(s(0, 0.0), null, null).status.odometerKm)
    }

    @Test fun `temperature and place out of bounds are unknown`() {
        val r = ReadingCheck.clean(s(0, 1.0, lat = 0.0, lon = 0.0, temp = 87.0), null, null)
        assertEquals(setOf(What.TEMPERATURE, What.PLACE), r.held)
        assertNull(r.status.latitude); assertNull(r.status.longitude); assertNull(r.status.altitude); assertNull(r.status.outsideTemp)
        for (t in listOf(-45.0, 0.0, 60.0)) assertEquals(emptySet<What>(), ReadingCheck.clean(s(0, 1.0, temp = t), null, null).held)
        assertFalse(ReadingCheck.place(91.0, 0.0)); assertFalse(ReadingCheck.place(10.0, 181.0)); assertFalse(ReadingCheck.place(10.0, null))
        assertTrue("on the prime meridian", ReadingCheck.place(51.5, 0.0))
    }

    @Test fun `counted for the report`() {
        val n = ReadingCheck.count(ReadingCheck.count(null, setOf(What.PLACE)), setOf(What.PLACE, What.LEVEL))
        assertEquals(mapOf(What.LEVEL to 1, What.PLACE to 2), ReadingCheck.counts(n)); assertEquals(emptyMap<What, Int>(), ReadingCheck.counts("x:y:z;"))
    }
}
