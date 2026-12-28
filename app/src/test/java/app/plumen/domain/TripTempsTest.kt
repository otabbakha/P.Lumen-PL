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
        val p = TripTemps.plan(trips, answers)
        assertEquals(listOf(trips[0] to trips[0].copy(temp = 4.5)), p.changes)
        assertEquals("one value says too little", 1, p.missing)
    }

    /** A repeated answer has no time of its own, and on a full day only the time was kept. */
    @Test fun answersWithoutTheirTextCountAsMissing() {
        val full = listOf(answer(0, 1.0), answer(12, 4.0), answer(20, null, text = false), answer(25, null, text = false))
        assertEquals(TripTemps.Plan(emptyList(), 1), TripTemps.plan(listOf(trip(1, 10, 30)), full))
        val same = listOf(answer(0, 1.0), answer(12, 4.0), answer(12, 4.0).copy(at = day + 1200, changed = false))
        assertEquals(0, TripTemps.plan(listOf(trip(1, 10, 30)), same).changes.size)
        // From before the first kept answer: not even counted.
        assertEquals(TripTemps.Plan(emptyList(), 0), TripTemps.plan(listOf(trip(1, -60, -30)), full))
    }

    @Test fun onlyAnswersFromTheTimeOfTheTripsAreRead() {
        val answers = listOf(answer(0, 1.0), answer(12, 4.0), answer(20, 5.0), answer(300, 9.0))
        assertEquals(listOf(4.0, 5.0), TripTemps.readings(answers, listOf(trip(1, 10, 30))).map { it.temp })
    }

    @Test fun whatWasAddedIsKept() {
        assertEquals(7L to mapOf(1L to -2.5, 9L to 11.0), TripTemps.decode(TripTemps.encode(7, mapOf(1L to -2.5, 9L to 11.0))))
        assertEquals(0L to emptyMap<Long, Double>(), TripTemps.decode(""))
        assertEquals(0L to emptyMap<Long, Double>(), TripTemps.decode(null))
    }
}
