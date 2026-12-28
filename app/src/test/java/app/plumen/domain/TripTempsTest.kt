package app.plumen.domain

import app.plumen.db.Trip
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TripTempsTest {
    private val day = 1_800_000_000L
    private fun answer(min: Int, temp: Double?, text: Boolean = true) = (day + min * 60L).let { at ->
        val air = if (temp == null) "" else ""","environment":{"air":{"temp":$temp}}"""
        RawAnswer(at, true, if (text) """{"updatedAt":"${Instant.ofEpochSecond(at)}"$air}""" else null)
    }
    private fun trip(id: Long, from: Int, to: Int, temp: Double? = null) = Trip(id = id, vehicleId = "v", startTs = day + from * 60L, endTs = day + to * 60L, distanceKm = 20.0, temp = temp)

    @Test fun onlyEmptyOnesWithTwoValuesOnTheWay() {
        val answers = listOf(answer(0, 1.0), answer(12, 4.0), answer(20, 5.0), answer(50, 9.0), answer(55, null), answer(80, 7.0), answer(90, 8.0))
        val trips = listOf(trip(1, 10, 30), trip(2, 45, 60), trip(3, 75, 95, temp = 2.0))
        assertEquals("one value says too little", mapOf(1L to 4.5), TripTemps.find(trips, answers))
    }

    /** A repeated answer has no time of its own, and on a full day only the time was kept. */
    @Test fun answersWithoutTheirTextDoNotCount() {
        val full = listOf(answer(0, 1.0), answer(12, 4.0), answer(20, null, text = false), answer(25, null, text = false))
        assertEquals(emptyMap<Long, Double>(), TripTemps.find(listOf(trip(1, 10, 30)), full))
        val same = listOf(answer(0, 1.0), answer(12, 4.0), answer(12, 4.0).copy(at = day + 1200, changed = false))
        assertEquals(emptyMap<Long, Double>(), TripTemps.find(listOf(trip(1, 10, 30)), same))
    }

    @Test fun onlyAnswersFromTheTimeOfTheTripsAreRead() {
        val answers = listOf(answer(0, 1.0), answer(12, 4.0), answer(20, 5.0), answer(300, 9.0))
        assertEquals(listOf(4.0, 5.0), TripTemps.readings(answers, listOf(trip(1, 10, 30))).map { it.temp })
    }
}
