package app.plumen.domain

import app.plumen.core.AppJson
import app.plumen.weather.WeatherClient
import app.plumen.weather.WeatherNow
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ClimateHintTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun ts(s: String) = LocalDateTime.parse(s).atZone(zone).toEpochSecond()
    private val workdays = listOf(true, true, true, true, true, false, false)
    private fun program(days: List<Boolean> = workdays, hour: Int = 7, minute: Int = 15, on: Boolean = true, slot: Int = 1) = ClimateProgram(slot, days, hour, minute, on)
    private fun day(i: Int) = List(7) { it == i }
    private fun forecast(now: Long, temp: Double) = WeatherNow(10.0, 0, true, now, (0..49).associate { now - now % 3600 + it * 3600L to temp }, 10.0, 20.0)

    // A Tuesday evening.
    private val now = ts("2026-05-05T20:00:00")
    private fun hint(p: List<ClimateProgram> = listOf(program()), f: WeatherNow? = forecast(now, 18.0), lat: Double? = 10.0, at: Long = now, quiet: Map<String, Long> = emptyMap()) =
        ClimateHint.of(p, f, lat, 20.0, at, zone, quiet)

    @Test fun mildFrom15To22() {
        assertNull(hint(f = forecast(now, 14.9)))
        assertEquals(15.0, hint(f = forecast(now, 15.0))!!.tempC, 0.0)
        assertEquals(22.0, hint(f = forecast(now, 22.0))!!.tempC, 0.0)
        assertNull(hint(f = forecast(now, 22.1)))
        assertEquals(ts("2026-05-06T07:15:00"), hint()!!.startTs)
    }

    @Test fun theForecastForTheStartCountsNotTheTemperatureNow() {
        val cold = WeatherNow(18.0, 0, true, now, (0..30).associate { now + it * 3600L to if (it < 5) 18.0 else 8.0 }, 10.0, 20.0)
        assertNull(hint(f = cold))
        // 07:15 lies a quarter of the way from 07:00 to 08:00.
        assertEquals(17.0, ClimateHint.tempAt(mapOf(0L to 16.0, 3600L to 20.0), 900)!!, 1e-9)
        assertNull(ClimateHint.tempAt(mapOf(0L to 16.0, 7200L to 20.0), 900))
        assertNull(ClimateHint.tempAt(mapOf(0L to 16.0), 900))
    }

    @Test fun alreadyOverTodayMeansTheNextDay() {
        val at = ts("2026-05-05T07:16:00")
        assertEquals(ts("2026-05-06T07:15:00"), hint(at = at, f = forecast(at, 18.0))!!.startTs)
        val exactly = ts("2026-05-05T07:15:00")
        assertEquals(ts("2026-05-06T07:15:00"), hint(at = exactly, f = forecast(exactly, 18.0))!!.startTs)
        // Friday evening: the next start is on Monday, too far away.
        val friday = ts("2026-05-08T20:00:00")
        assertNull(hint(at = friday, f = forecast(friday, 18.0)))
    }

    @Test fun sundayToMonday() {
        val sunday = ts("2026-05-10T20:00:00")
        assertEquals(ts("2026-05-11T07:15:00"), hint(at = sunday, f = forecast(sunday, 18.0))!!.startTs)
        // Only on Tuesdays, just started: again in a week.
        assertEquals(ts("2026-05-12T07:15:00"), ClimateHint.nextStart(program(day(1)), ts("2026-05-05T08:00:00"), zone))
    }

    @Test fun clockChange() {
        val every = List(7) { true }
        // Spring: the night has one hour less. Autumn: one more, so 25 hours are too far.
        val spring = ts("2026-03-28T20:00:00")
        assertEquals(10 * 3600L + 900, hint(listOf(program(every)), forecast(spring, 18.0), at = spring)!!.startTs - spring)
        val autumn = ts("2026-10-24T20:00:00")
        assertEquals(12 * 3600L + 900, hint(listOf(program(every)), forecast(autumn, 18.0), at = autumn)!!.startTs - autumn)
        val justStarted = ts("2026-10-24T07:16:00")
        assertNull(hint(listOf(program(every)), forecast(justStarted, 18.0), at = justStarted))
        // 02:30 does not exist in that night: it still gives a start.
        assertNotNull(hint(listOf(program(every, 2, 30)), forecast(spring, 18.0), at = spring))
    }

    @Test fun onlyTheNextProgramCounts() {
        val f = WeatherNow(10.0, 0, true, now, (0..30).associate { now + it * 3600L to if (it < 12) 9.0 else 18.0 }, 10.0, 20.0)
        val late = program(hour = 12, minute = 0, slot = 2)
        assertNull(hint(listOf(late, program()), f))
        assertEquals(ts("2026-05-06T12:00:00"), hint(listOf(late, program(on = false)), f)!!.startTs)
    }

    @Test fun noHintWithoutScheduleOrForecast() {
        assertNull(hint(listOf(program(on = false))))
        assertNull(hint(Programs.parse(null)))
        assertNull(hint(listOf(program(List(7) { false }))))
        assertNull(hint(f = null)) // weather off
        assertNull(hint(f = WeatherNow(18.0, 0, true, now))) // saved by an older version
        assertNotNull(hint(f = forecast(now - 6 * 3600, 18.0)))
        assertNull(hint(f = forecast(now - 6 * 3600 - 1, 18.0)))
    }

    @Test fun onlyNearTheCar() {
        assertNotNull(hint(lat = 10.17)) // about 19 km
        assertNull(hint(lat = 10.19)) // about 21 km
        assertNull(hint(lat = null))
    }

    @Test fun keptOnIsQuietForAWeekAndAChangedProgramIsNew() {
        val quiet = mapOf(ClimateHint.key(program()) to now + ClimateHint.QUIET_SEC)
        assertNull(hint(quiet = quiet))
        assertNull(hint(listOf(program(slot = 3)), quiet = quiet))
        assertNotNull(hint(listOf(program(minute = 20)), quiet = quiet))
        assertNotNull(hint(listOf(program(day(2))), quiet = quiet))
        val later = now + ClimateHint.QUIET_SEC
        assertNotNull(hint(at = later, f = forecast(later, 18.0), quiet = quiet))
        assertEquals(quiet, ClimateHint.decodeQuiet(ClimateHint.encodeQuiet(quiet + ("old" to now), now)))
        assertTrue(ClimateHint.decodeQuiet(null).isEmpty())
        assertTrue(ClimateHint.decodeQuiet("").isEmpty())
    }

    @Test fun readsTheHoursAndOldSavedWeather() {
        val answer = """{"current":{"time":1777975200,"temperature_2m":12.5,"weather_code":2,"is_day":1},
            "hourly":{"time":[1777975200,1777978800,1777982400],"temperature_2m":[12.5,null,14.0]}}"""
        val w = WeatherClient(OkHttpClient()).parse(AppJson.parseToJsonElement(answer), 10.0, 20.0, now)
        assertEquals(mapOf(1777975200L to 12.5, 1777982400L to 14.0), w.hours)
        assertEquals(12.5, w.tempC, 0.0)
        assertEquals(w, AppJson.decodeFromString(WeatherNow.serializer(), AppJson.encodeToString(WeatherNow.serializer(), w)))
        val old = AppJson.decodeFromString(WeatherNow.serializer(), """{"tempC":6.0,"code":3,"day":true,"fetchedAt":1}""")
        assertTrue(old.hours.isEmpty())
    }

    @Test fun theDemoShowsIt() {
        val s = DemoData.status(now, 60.0, charging = false, plugged = true, climate = false, odometer = 1.0)
        assertNotNull(ClimateHint.of(Programs.parse(s.programsJson), DemoData.forecast(now), s.latitude, s.longitude, now, zone))
    }
}
