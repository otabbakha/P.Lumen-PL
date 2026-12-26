package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class DriveCheckTest {
    // 2030-01-01 10:00 UTC, made-up places and mileage
    private val t0 = 1893492000L
    private fun read(min: Int, odo: Double, soc: Double, lon: Double = 1.0, reported: Int = min) = VehicleStatus(
        fetchedAt = t0 + min * 60, updatedAt = t0 + reported * 60, soc = soc, odometerKm = odo, odometerAt = t0 + reported * 60,
        latitude = 1.0, longitude = lon, positionAt = t0 + reported * 60, moving = true,
    )

    private fun log(vararg s: VehicleStatus): String {
        var l: String? = null
        s.forEachIndexed { i, r -> l = DriveCheck.add(l, s.getOrNull(i - 1), r) }
        return l!!
    }

    @Test fun countsWhatIsNewAndHowOften() {
        val l = log(read(0, 11111.0, 60.0), read(1, 11111.0, 60.0, reported = 0), read(6, 11118.0, 58.0, reported = 5), read(12, 11126.0, 58.0, reported = 11))
        assertEquals(
            listOf("1 Jan 10:00–10:12 · 4 readings · mileage new 2×, every 6 min, 1 min old, +15.0 km · battery new 1×, every 6 min, 1 min old · position new 0×"),
            DriveCheck.summary(l, ZoneOffset.UTC),
        )
    }

    @Test fun aPauseStartsANewDriveAndTheNewestComesFirst() {
        val l = log(read(0, 11111.0, 60.0), read(5, 11115.0, 59.0), read(60, 11115.0, 59.0, lon = 1.1), read(61, 11115.0, 59.0, lon = 1.1))
        val s = DriveCheck.summary(l, ZoneOffset.UTC)
        assertEquals(2, s.size)
        assertTrue(s[0], s[0].startsWith("1 Jan 11:00–11:01 · 2 readings · mileage new 0×"))
        // What happened in the pause is not new on the road.
        assertTrue(s[0], s[0].endsWith("position new 0×"))
    }

    @Test fun neitherPlacesNorTheMileageAreKept() {
        val l = log(read(0, 11111.0, 60.0, lon = 1.2345), read(5, 11115.0, 59.0, lon = 1.3456))
        listOf("11111", "11115", "1.2345", "1.3456").forEach { assertFalse(it, it in l) }
    }

    @Test fun sevenDaysOnly() {
        val l = log(read(0, 11111.0, 60.0))
        assertEquals("", DriveCheck.recent(l, t0 + 7 * 86400 + 1))
        assertEquals(l, DriveCheck.recent(l, t0 + 7 * 86400))
        assertEquals(emptyList<String>(), DriveCheck.summary(null))
    }
}
