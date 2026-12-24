package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Invented trips between places that do not exist. */
class TripFileTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toEpochSecond()
    private val now = at("2026-12-24T12:00:00")
    private val head = "Tag;Ab;An;Dauer;Von;Nach;Weg;Kilometerstand (km);Verbrauch (l/100km);Preis (EUR/l);Kosten (EUR);Art;"
    private fun row(date: String, from: String, to: String, km: Int, odo: Int, lasted: String = "00:10", use: String = "-") =
        "\"$date\";$from;$to;\"$lasted\";\"Musterweg 1  00001 Musterstadt\";\"Beispielallee 2; Hof\";\"$km\";$odo;$use;\"0\";\"0\";\"\""
    private fun read(vararg rows: String, head: String = this.head) = TripFile.read(("\uFEFF" + (listOf(head) + rows).joinToString("\r\n") + "\r\n").toByteArray(), zone, now)
    private fun rows(vararg rows: String) = read(*rows) as TripFile.Rows
    private fun why(r: TripFile.Read) = (r as TripFile.Refused).why

    private val three = arrayOf(row("20/09/26", "12:48", "12:59", 5, 1005), row("20/09/26", "13:30", "13:31", 0, 1005), row("02/10/26", "08:00", "08:40", 30, 1035))
    private fun plan(file: TripFile.Rows, saved: List<Trip> = emptyList(), odo: Double? = 2000.0, odoAt: Long? = now) = TripFile.plan(file, saved, "v", odo, odoAt, 77)
    private fun saved(from: String, to: String, a: Double, b: Double, cat: TripCategory = TripCategory.PRIVATE, id: Long = 1) =
        Trip(id = id, vehicleId = "v", startTs = at(from), endTs = at(to), distanceKm = b - a, startOdo = a, endOdo = b, kwh = 1.0, category = cat)

    @Test fun readsTheTrips() {
        val f = rows(*three)
        assertEquals(1, f.zero); assertEquals(2, f.rows.size)
        assertEquals(TripFile.Row(at("2026-09-20T12:48:00"), at("2026-09-20T12:59:00"), 5.0, 1005.0, null, "Musterweg 1 00001 Musterstadt", "Beispielallee 2; Hof"), f.rows[0])
        val t = plan(f)!!.fresh.last()
        assertEquals(1005.0, t.startOdo!!, 0.0); assertEquals(1035.0, t.endOdo!!, 0.0); assertEquals(30.0, t.distanceKm, 0.0); assertEquals(45.0, t.avgSpeed!!, 0.0)
        assertNull(t.kwh); assertNull(t.fuelL); assertNull(t.startLat); assertEquals("file", t.source); assertEquals(77L, t.fileId)
        assertEquals(f, rows(*three.reversedArray()))
    }

    @Test fun fuelComesFromTheConsumption() {
        val f = rows(row("20/09/26", "12:00", "13:00", 50, 1050, use = "6,4"), row("21/09/26", "12:00", "13:00", 50, 1100, use = "0"))
        assertEquals(listOf(3.2, null), plan(f)!!.fresh.map { it.fuelL })
    }

    /** Commas, points in dates, English times, the year first, and no byte order mark. */
    @Test fun otherWaysOfWriting() {
        val a = TripFile.read("Date,From,To,Way (km),Odometer (km)\n09/20/2026,1:05 PM,1:20 PM,7,107\n".toByteArray(), zone, now) as TripFile.Rows
        assertEquals(at("2026-09-20T13:05:00"), a.rows[0].start); assertNull(a.rows[0].from)
        val b = TripFile.read("Datum;Ab;An;km;Stand\n05.06.2026;13:05;13:20;7;107\n".toByteArray(), zone, now) as TripFile.Rows
        assertEquals(at("2026-06-05T13:05:00"), b.rows[0].start)
        val c = TripFile.read("Date;Départ;Arrivée;Trajet (km);Compteur (km)\n2026-06-05;13:05;13:20;7;107\n".toByteArray(charset("windows-1252")), zone, now) as TripFile.Rows
        assertEquals(at("2026-06-05T13:20:00"), c.rows[0].end)
    }

    @Test fun theDayOrTheMonthFirstMustBeCertain() {
        // Both would do.
        assertEquals(TripFile.Problem.DATES, why(read(row("05/06/26", "12:00", "12:10", 5, 1005))))
        // Only one of them keeps the mileage rising: 6 May before 1 June, not 5 June after 6 January.
        val f = rows(row("06/05/26", "12:00", "12:10", 5, 1005), row("01/06/26", "12:00", "12:10", 5, 1010))
        assertEquals(at("2026-05-06T12:00:00"), f.rows[0].start)
        // Only one of them is not in the future.
        val june = TripFile.read((head + "\n" + row("01/09/26", "12:00", "12:10", 5, 1005)).toByteArray(), zone, at("2026-06-10T12:00:00")) as TripFile.Rows
        assertEquals(at("2026-01-09T12:00:00"), june.rows[0].start)
    }

    @Test fun otherFilesAreRefused() {
        assertEquals(TripFile.Problem.EMPTY, why(TripFile.read(ByteArray(0), zone, now)))
        assertEquals(TripFile.Problem.EMPTY, why(read()))
        assertEquals(TripFile.Problem.EMPTY, why(read(row("20/09/26", "12:00", "12:10", 0, 1005))))
        assertEquals(TripFile.Problem.COLUMNS, why(TripFile.read("a;b;c\n1;2;3\n".toByteArray(), zone, now)))
        assertEquals(TripFile.Problem.COLUMNS, why(TripFile.read(ByteArray(3000) { (it * 7).toByte() }, zone, now)))
        assertEquals(TripFile.Problem.COLUMNS, why(read(*three, "Summe;;;;;;35;;;;;")))
        assertEquals(TripFile.Problem.UNIT, why(read(*three, head = head.replace("(km)", ""))))
        assertEquals(TripFile.Problem.UNIT, why(read(*three, head = head.replace("Weg", "Weg (mi)"))))
        assertEquals(TripFile.Problem.ORDER, why(read(row("20/09/26", "12:00", "12:10", 5, 1005), row("21/09/26", "12:00", "12:10", 5, 900))))
        // More kilometres than the mileage went up.
        assertEquals(TripFile.Problem.ORDER, why(read(row("20/09/26", "12:00", "12:10", 5, 1005), row("21/09/26", "12:00", "12:10", 9, 1010))))
        assertEquals(TripFile.Problem.DATES, why(read(row("20/09/27", "12:00", "12:10", 5, 1005))))
    }

    @Test fun nightsAndTheChangeOfTheClock() {
        fun one(date: String, a: String, b: String, lasted: String) = rows(row(date, a, b, 5, 1005, lasted)).rows[0].let { it.end - it.start }
        assertEquals(20 * 60L, one("20/09/26", "23:50", "00:10", "00:20"))
        // Forward in spring, back in autumn: 02:30 comes twice.
        assertEquals(20 * 60L, one("29/03/26", "01:50", "03:10", "00:20"))
        assertEquals(80 * 60L, one("25/10/26", "01:50", "02:10", "01:20"))
        assertEquals(20 * 60L, one("25/10/26", "01:50", "02:10", "00:20"))
        assertEquals(20 * 60L, one("25/10/26", "02:50", "02:10", "00:20"))
        assertEquals(at("2026-10-26T08:00:00"), rows(row("26/10/26", "08:00", "08:10", 5, 1005)).rows[0].start)
    }

    // ---------- comparing ----------

    @Test fun savedTripsAreLeftOut() {
        val f = rows(*three)
        // By time, without a mileage and two minutes off.
        assertEquals(listOf(30.0), plan(f, listOf(saved("2026-09-20T12:50:00", "2026-09-20T13:01:00", 0.0, 5.0).copy(startOdo = null, endOdo = null)))!!.fresh.map { it.distanceKm })
        // By kilometres: cut in two, and an hour off.
        val parts = listOf(saved("2026-10-02T09:00:00", "2026-10-02T09:20:00", 1004.6, 1015.0), saved("2026-10-02T09:22:00", "2026-10-02T09:40:00", 1015.2, 1034.8, id = 2))
        val p = plan(f, parts)!!
        assertEquals(listOf(5.0), p.fresh.map { it.distanceKm }); assertEquals(1, p.saved); assertEquals(1, p.zero)
        // Between two saved trips, 5 km are missing: those are new.
        val around = listOf(saved("2026-09-20T10:00:00", "2026-09-20T10:20:00", 980.0, 1000.0), saved("2026-09-20T14:00:00", "2026-09-20T14:20:00", 1005.0, 1020.0, id = 2))
        assertEquals(5.0, plan(rows(three[0]), around)!!.fresh.single().distanceKm, 0.0)
    }

    /** One kilometre right after or before a saved trip is not part of it. */
    @Test fun aShortTripNextToASavedOneIsNew() {
        val f = rows(row("20/09/26", "15:00", "15:05", 1, 1021))
        val before = saved("2026-09-20T10:00:00", "2026-09-20T10:20:00", 1000.0, 1020.0)
        val after = saved("2026-09-20T18:00:00", "2026-09-20T18:20:00", 1021.0, 1040.0, id = 2)
        assertEquals(1, plan(f, listOf(before))!!.fresh.size); assertEquals(1, plan(f, listOf(after))!!.fresh.size)
        val file = plan(f)!!.fresh.map { it.copy(id = 9) }
        assertTrue(TripFile.replaced(file, listOf(before, after)).delete.isEmpty())
        // The same kilometres at another time.
        assertEquals(1, TripFile.replaced(file, listOf(before.copy(endOdo = 1020.8))).delete.size)
    }

    @Test fun theSameFileTwiceAddsNothing() {
        val f = rows(*three)
        val again = plan(f, plan(f)!!.fresh.mapIndexed { i, t -> t.copy(id = i + 1L) })!!
        assertEquals(0, again.fresh.size); assertEquals(2, again.saved)
    }

    @Test fun anotherCarIsRefused() {
        val f = rows(*three)
        assertNull(plan(f, odo = 1000.0))
        // Read before the last trip: it could not know those kilometres yet.
        assertEquals(2, plan(f, odo = 1005.0, odoAt = at("2026-10-02T07:00:00"))!!.fresh.size)
        assertNull(plan(f, odo = 900.0, odoAt = at("2026-10-02T07:00:00")))
        assertEquals(2, plan(f, odo = 900.0, odoAt = null)!!.fresh.size)
        assertNull(plan(f, listOf(saved("2026-09-25T10:00:00", "2026-09-25T10:20:00", 5000.0, 5020.0))))
        assertNull(plan(f, listOf(saved("2026-12-01T10:00:00", "2026-12-01T10:20:00", 500.0, 520.0))))
        assertEquals(2, plan(f, listOf(saved("2026-12-01T10:00:00", "2026-12-01T10:20:00", 1500.0, 1520.0)), odo = null)!!.fresh.size)
    }

    /** The trip history delivers the drive later, cut in two: both keep the category. */
    @Test fun theHistoryTakesThePlace() {
        val file = plan(rows(*three))!!.fresh.mapIndexed { i, t -> t.copy(id = 10L + i, category = TripCategory.TAX) }
        val parts = listOf(saved("2026-10-02T08:00:10", "2026-10-02T08:20:00", 1004.6, 1015.0), saved("2026-10-02T08:22:00", "2026-10-02T08:40:00", 1015.0, 1034.8, id = 2))
        val r = TripFile.replaced(file, parts + saved("2026-10-03T08:00:00", "2026-10-03T08:20:00", 1034.8, 1050.0, id = 3))
        assertEquals(listOf(11L), r.delete.map { it.id })
        assertEquals(listOf(1L to TripCategory.TAX, 2L to TripCategory.TAX), r.update.map { it.id to it.category })
        // What the user set there stays.
        assertTrue(TripFile.replaced(file, parts.map { it.copy(category = TripCategory.BUSINESS) }).update.isEmpty())
        val c = TripCleanup.plan(file + parts)
        assertEquals(listOf(11L), c.delete.map { it.id }); assertEquals(2, c.update.size); assertEquals(0, c.leftAlone)
        assertEquals(0, TripCleanup.plan(file).doubles)
    }

    /** A backup has the same trip with its energy: that one comes in, the one from the file goes. The other way round nothing happens. */
    @Test fun aBackupTakesThePlaceToo() {
        val file = plan(rows(*three))!!.fresh.mapIndexed { i, t -> t.copy(id = 10L + i, category = TripCategory.TAX) }
        val full = saved("2026-10-02T08:00:10", "2026-10-02T08:40:00", 1004.6, 1034.8)
        val m = TripMerge.plan(file, listOf(full))
        assertEquals(listOf(11L), m.delete.map { it.id }); assertEquals(TripCategory.TAX, m.insert.single().category); assertEquals(1.0, m.insert.single().kwh!!, 0.0)
        val back = TripMerge.plan(listOf(full), file)
        assertEquals(listOf(5.0), back.insert.map { it.distanceKm }); assertTrue(back.update.isEmpty() && back.delete.isEmpty())
    }

    @Test fun noEstimateAndNoGaps() {
        val t = plan(rows(*three))!!.fresh.last().copy(id = 1)
        val log = listOf(SocPoint(t.startTs - 60, 80.0, false, false, 1005.0), SocPoint(t.endTs + 60, 70.0, false, false, 1035.0))
        assertTrue(SocLog.estimateAll(log, listOf(t), 45.0).isEmpty())
        assertEquals(1, SocLog.estimateAll(log, listOf(t.copy(source = "cloud")), 45.0).size)
        assertEquals(false, TripImporter.hasGaps(t))
    }

    @Test fun countsForKilometresOnly() {
        val t = plan(rows(*three))!!.fresh
        val s = Stats.summary(t + saved("2026-10-03T08:00:00", "2026-10-03T08:20:00", 1035.0, 1045.0), 3, emptyList(), 0.3, 1.8)
        assertEquals(45.0, s.distanceKm, 0.0); assertEquals(1.0, s.kwh, 0.0); assertEquals(10.0, s.kwhPer100!!, 1e-9); assertEquals(2, s.withoutUse)
        assertEquals(0, Stats.summary(t.map { it.copy(fuelL = 1.0) }, 2, emptyList(), 0.3, 1.8).withoutUse)
        assertEquals(listOf("Musterweg 1 00001 Musterstadt", "Beispielallee 2; Hof"), DayPlan.addresses(TripGroup(listOf(t[0]))))
    }
}
