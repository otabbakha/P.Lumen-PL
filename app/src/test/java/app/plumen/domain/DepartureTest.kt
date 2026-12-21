package app.plumen.domain

import app.plumen.data.AppSettings
import app.plumen.data.PriceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DepartureTest {
    private fun at(day: Int, h: Int, m: Int = 0): Long =
        LocalDate.of(2026, 12, day).atTime(LocalTime.of(h, m)).atZone(Stats.zone).toEpochSecond()

    @Test fun nextIsTodayOrTomorrow() {
        assertEquals(at(21, 22), Departure.next(at(21, 20), 22, 0))
        assertEquals(at(22, 7, 30), Departure.next(at(21, 20), 7, 30))
    }

    @Test fun fixedPriceStartsAsLateAsPossible() {
        // 50 kWh, 60 % → 80 % = 10 kWh at 5 kW = 2 h, plus 30 min buffer
        val p = Departure.plan(at(21, 20), at(22, 7, 30), 60.0, 80, true, 50.0, 5.0, AppSettings())
        assertEquals(at(22, 5), p.startTs)
        assertEquals(at(22, 7), p.readyTs)
        assertEquals(at(22, 7, 10), p.climateTs)
    }

    @Test fun tariffStartsInsideCheapHours() {
        // cheap 22:00–04:00: 2 h of charging fits completely before 04:00
        val s = AppSettings(priceMode = PriceMode.TARIFF, electricityPrice = 0.40, lowPrice = 0.25, lowFrom = 22 * 60, lowTo = 4 * 60)
        val p = Departure.plan(at(21, 20), at(22, 7, 30), 60.0, 80, false, 50.0, 5.0, s)
        val start = p.startTs!!
        assertTrue(start >= at(21, 22) && start + 2 * 3600 <= at(22, 4))
        assertNull(p.climateTs)
    }

    @Test fun fullEnoughNeedsNoCharging() {
        val p = Departure.plan(at(21, 20), at(22, 7, 30), 85.0, 80, false, 50.0, 7.4, AppSettings())
        assertNull(p.startTs)
    }

    @Test fun homePowerIsMedianOfCurves() {
        val h = 3600L
        val curves = listOf(
            listOf(0L to 20.0, 2 * h to 40.0), // 10 % / h × 50 kWh = 5 kW
            listOf(0L to 20.0, h to 34.8),     // 7.4 kW
            listOf(0L to 20.0, h to 42.0),     // 11 kW
            listOf(0L to 20.0, 600L to 22.0),  // too short
        )
        assertEquals(7.4, Departure.homeKw(curves, 50.0)!!, 0.01)
    }

    @Test fun tooLittleTimeSaysWhatIsReached() {
        // 1 h left at 5 kW on 50 kWh = +10 %: 60 % → 70 %, not 80 %
        val p = Departure.plan(at(21, 20), at(21, 21), 60.0, 80, false, 50.0, 5.0, AppSettings())
        assertEquals(at(21, 20), p.startTs)
        assertEquals(70.0, p.reachSoc!!, 0.01)
    }
}
