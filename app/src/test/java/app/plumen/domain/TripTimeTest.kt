package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.ui.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The driving time of a trip with stops, and what the whole way took. */
class TripTimeTest {
    /** Parts as minutes from and to, with seconds on top. */
    private fun group(vararg parts: Pair<Double, Double>) = TripGroup(parts.map { (a, b) -> Trip(vehicleId = "v", startTs = (a * 60).toLong(), endTs = (b * 60).toLong(), distanceKm = 50.0) })

    @Test fun wholeTimeIsDrivingPlusStops() {
        val g = group(0.0 to 88.0, 119.0 to 198.0, 236.0 to 300.0)
        assertEquals(231 * 60L, g.drivingSec)
        assertEquals(300, g.wholeMin)
        assertEquals(69, g.stoodMin)
    }

    @Test fun theShownMinutesAlwaysAddUp() {
        for (s in 0..59 step 7) for (e in 0..59 step 11) {
            val g = group(0.0 to 40 + s / 60.0, 60 + e / 60.0 to 101.5, 120 + s / 60.0 to 150 + e / 60.0)
            fun min(text: String) = Regex("(?:(\\d+) h )?(\\d+) min").matchEntire(text)!!.destructured.let { (h, m) -> (h.toIntOrNull() ?: 0) * 60 + m.toInt() }
            assertEquals(min(Fmt.duration(g.wholeMin * 60L)), min(Fmt.duration(g.drivingSec)) + min(Fmt.duration(g.stoodMin!! * 60L)))
        }
    }

    @Test fun nothingWithoutAStopWorthIt() {
        assertNull(group(0.0 to 47.0).stoodMin)
        assertNull(group(0.0 to 20.0, 24.0 to 47.0).stoodMin)
        assertEquals(5, group(0.0 to 20.0, 25.0 to 47.0).stoodMin)
    }
}
