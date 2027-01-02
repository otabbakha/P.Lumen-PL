package app.plumen.car

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

/** Two made-up countries side by side: AA west of 11.0 degrees east, BB east of it. */
class ChargerFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 1_000_000_000_000L
    private var offline = false
    private val asked = mutableListOf<String>()
    private val source = mutableMapOf<String, ByteArray>()
    private val dir get() = File(tmp.root, "chargers")

    private fun gz(vararg lines: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(lines.joinToString("") { l -> "$l\n" }.toByteArray()) } }.toByteArray()
    private fun list(date: String, aa: Int, bb: Int) =
        """{"version":1,"countries":{"AA":{"date":"$date","stations":$aa,"bytes":1,"cells":["98,21"]},"BB":{"date":"$date","stations":$bb,"bytes":1,"cells":["98,22","98,23"]}}}""".toByteArray()

    private fun files(app: Int = 1) = ChargerFiles(dir, CoroutineScope(Dispatchers.Unconfined), { time }, app) { name, _ ->
        asked += name
        if (offline) throw IOException("offline")
        source[name] ?: throw IOException("HTTP 404")
    }

    private fun start(): ChargerFiles {
        source["index.json"] = list("2026-01-01", 2, 2)
        source["AA.tsv.gz"] = gz("4920000\t1060000\t2\t150\t1\tNorth\tNet", "4920000\t1099000\t4\t22\t2\tBorder A\t")
        source["BB.tsv.gz"] = gz("4920000\t1101000\t\t\t0\t\t", "4920000\t1170000\t8\t300\t3\tEast\t")
        return files()
    }

    private fun near(f: ChargerFiles, lat: Double, lon: Double, km: Double = 5.0) = runBlocking { f.within(listOf(lat to lon), km) }

    @Test fun loadsTheCountryOnceAndThenWorksOffline() {
        val f = start()
        assertEquals(listOf("North"), near(f, 49.2, 10.6)!!.map { it.name })
        assertEquals(listOf("index.json", "AA.tsv.gz"), asked)
        assertEquals(listOf(StoredCountry("AA", "2026-01-01", 2, source["AA.tsv.gz"]!!.size.toLong())), f.stored())
        offline = true
        val c = near(files(), 49.2, 10.61)!!.single()
        assertEquals("North Net", c.operator)
        assertTrue(c.ccs && !c.type2 && c.points == 2 && c.maxKw == 150.0)
        assertEquals(0.7, c.distanceKm, 0.1)
        assertEquals(2, asked.size)
    }

    @Test fun nearTheBorderTheNeighbourComesAlong() {
        val f = start()
        assertEquals(listOf("Border A", ""), near(f, 49.2, 10.99)!!.map { it.name })
        assertEquals(listOf("AA", "BB"), f.stored().map { it.code })
    }

    @Test fun theCarIsInTheCountryOfTheNearestStation() {
        val f = start()
        source["index.json"] = list("2026-01-01", 2, 2).decodeToString().replace("\"98,22\"", "\"98,21\",\"98,22\"").toByteArray()
        assertNull(runBlocking { f.countryAt(49.2, 10.6) })
        near(f, 49.2, 10.99)
        asked.clear()
        assertEquals("AA", runBlocking { f.countryAt(49.2, 10.98) })
        assertEquals("BB", runBlocking { f.countryAt(49.2, 11.4) })
        assertNull(runBlocking { f.countryAt(31.0, -8.0) })
        assertTrue(asked.isEmpty())
    }

    @Test fun tellsWhatIsOnItsWayAndWhatFailed() {
        val f = start()
        near(f, 49.2, 10.6)
        assertTrue(f.loads.value.isEmpty())
        // A newer list, but its file is missing: the old one stays and the page can say so.
        time += ChargerFiles.DAY_MS * 420_000
        source["index.json"] = list("2026-02-01", 2, 2)
        val aa = source.remove("AA.tsv.gz")!!
        near(f, 49.2, 10.6)
        assertEquals(mapOf("AA" to ChargerLoad(failed = true)), f.loads.value)
        assertEquals(listOf("AA"), f.stored().map { it.code })
        source["AA.tsv.gz"] = aa
        runBlocking { f.delete("AA") }
        assertTrue(f.loads.value.isEmpty())
        // A country that never came leaves nothing behind.
        source.remove("BB.tsv.gz")
        near(f, 49.2, 11.7)
        assertTrue(f.loads.value.isEmpty())
    }

    @Test fun aCountryWithoutAFileIsLeftToTheServers() {
        val f = start()
        // Beside a country with one, on the spot and as a stretch of a route.
        assertNull(near(f, 49.7, 11.7))
        assertNull(near(f, 49.2, 12.2))
        assertNull(runBlocking { f.within(listOf(49.2 to 11.7, 49.2 to 12.2, 49.2 to 12.7), 2.5, fast = true) })
        // The background check still finds the country of an empty area, and nothing far away.
        runBlocking { f.keep(49.7, 11.7) }
        assertEquals(listOf("BB"), f.stored().map { it.code })
        runBlocking { files().keep(31.0, -8.0) }
        assertEquals(listOf("BB"), f.stored().map { it.code })
    }

    @Test fun noStationInTheCircleButInTheSquare() {
        assertEquals(emptyList<Charger>(), near(start(), 49.3, 11.4))
    }

    @Test fun aRouteNeedsAllItsCountries() {
        val f = start()
        val road = listOf(49.2 to 10.6, 49.2 to 11.7)
        assertEquals(listOf("North", "East"), runBlocking { f.within(road, 2.5, fast = true) }!!.map { it.name })
        source.remove("BB.tsv.gz")
        runBlocking { f.delete("BB") }
        assertNull(runBlocking { f.within(road, 2.5, fast = true) })
        // Around the car the stored ones are shown.
        assertEquals(listOf("Border A"), near(f, 49.2, 10.99)!!.map { it.name })
    }

    @Test fun stationsBesideTheRoadAreFoundEverywhereAlongIt() {
        val f = start()
        // A straight road to the east, one point every 300 m or so.
        val road = app.plumen.route.Routing.withDistance((0..60).map { 49.2 to 10.6 + it * 0.0041 })
        val wide = app.plumen.route.Routing.sample(road, 3.0)
        // In the middle between two points 3 km apart: 2.4 km beside the road, and 2.7 km.
        val lon = ((wide[1].lon + wide[2].lon) / 2 * 1e5).toInt()
        source["AA.tsv.gz"] = gz("4922158\t$lon\t4\t300\t1\tBeside\t", "4922428\t$lon\t4\t300\t1\tToo far\t")
        assertEquals(emptyList<Charger>(), runBlocking { f.within(wide.map { it.lat to it.lon }, 2.5, fast = true) })
        assertEquals(listOf("Beside"), runBlocking { Chargers(okhttp3.OkHttpClient(), f).alongRoute(road) }.map { it.name })
    }

    @Test fun aSpotWithTwoEntriesIsOneLineAndCountsOnce() {
        val f = start()
        source["AA.tsv.gz"] = gz(
            *Array(3) { "492000$it\t1060000\t4\t300\t1\tNet $it\t" }, *Array(3) { "492000$it\t1060000\t2\t22\t2\tNet $it\t" },
        )
        val c = Chargers(okhttp3.OkHttpClient(), f)
        val l = runBlocking { c.near(49.2, 10.6, radiusKm = 8, limit = 3, withFast = true) }
        assertEquals(listOf("Net 0", "Net 1", "Net 2"), l.map { it.name })
        assertEquals(setOf(Slower(2, 22.0)), l.map { it.slower }.toSet())
        assertEquals(listOf(null), runBlocking { c.near(49.2, 10.6, radiusKm = 8, limit = 3, minKw = 50) }.map { it.slower }.distinct())
    }

    @Test fun renewsOnlyTheCountryInUseAndOnlyWithACompleteFile() {
        val f = start()
        near(f, 49.2, 10.6); near(f, 49.2, 11.7)
        source["index.json"] = list("2026-01-08", 2, 2)
        asked.clear()
        near(f, 49.2, 10.6)
        assertEquals(emptyList<String>(), asked)
        // A day later half a file arrives: the old one stays.
        val whole = source["AA.tsv.gz"]!!
        source["AA.tsv.gz"] = gz("4920000\t1060000\t2\t150\t1\tNorth\tNet")
        File(dir, "index.json").setLastModified(time)
        time += ChargerFiles.DAY_MS
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
        assertEquals(listOf("index.json", "AA.tsv.gz"), asked)
        assertEquals("2026-01-01", f.stored().first { it.code == "AA" }.date)
        // Not asked for again at once, but after an hour.
        source["AA.tsv.gz"] = whole
        near(f, 49.2, 10.6)
        assertEquals(2, asked.size)
        time += ChargerFiles.HOUR_MS
        near(f, 49.2, 10.6)
        assertEquals(listOf("2026-01-08", "2026-01-01"), f.stored().map { it.date })
    }

    @Test fun aDeletedCountryComesBackOnlyWithASearch() {
        val f = start()
        near(f, 49.2, 10.6)
        runBlocking { f.delete("AA"); f.keep(49.2, 10.6) }
        assertEquals(emptyList<StoredCountry>(), f.stored())
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
        assertEquals(listOf("AA"), f.stored().map { it.code })
    }

    @Test fun damagedLinesAndFiles() {
        assertNull(ChargerFiles.parse("4920000\t1060000\t2"))
        assertNull(ChargerFiles.parse("99999999\t1060000\t2\t\t\tA\t"))
        val f = start()
        near(f, 49.2, 10.6)
        File(dir, "AA.tsv.gz").writeText("broken")
        assertNull(near(f, 49.2, 10.6))
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
    }

    @Test fun whatIsNearComesWithTheCountryAndIsNeverNeeded() {
        val f = start()
        source["index.json"] = list("2026-01-01", 2, 2).decodeToString().replace("\"AA\":{", "\"AA\":{\"near\":\"2026-01-01\",").toByteArray()
        source["AA.near.tsv.gz"] = gz("4920000\t1060000\t11", "broken")
        assertEquals(listOf(Nearby.TOILETS, Nearby.FOOD, Nearby.SHOP), near(f, 49.2, 10.6)!!.single().nearby())
        assertEquals(listOf("index.json", "AA.tsv.gz", "AA.near.tsv.gz"), asked)
        assertEquals((source["AA.tsv.gz"]!!.size + source["AA.near.tsv.gz"]!!.size).toLong(), f.stored().single().bytes)
        assertEquals(emptyList<Nearby>(), near(f, 49.2, 11.7)!!.single().nearby())
        // Damaged on the phone: the stations stay.
        dir.listFiles()!!.single { ".near." in it.name }.writeText("broken")
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
        runBlocking { f.delete("AA") }
        assertTrue(dir.listFiles()!!.none { ".near." in it.name })
    }

    /** The list with another file for AA, which also has the stations of a register. */
    private fun withRegister(date: String = "2026-01-01") = list("2026-01-01", 2, 2).decodeToString().replace(
        "\"AA\":{", "\"AA\":{\"near\":\"2026-01-01\",\"more\":{\"file\":\"AA.reg\",\"date\":\"$date\",\"stations\":2,\"bytes\":1,\"cells\":[\"98,21\"],\"near\":\"2026-01-01\"},",
    ).toByteArray()

    @Test fun aFileWithARegisterTakesThePlaceOfTheOther() {
        val f = start()
        near(f, 49.2, 10.6)
        // The next day.
        File(dir, "index.json").setLastModified(time)
        source["index.json"] = withRegister()
        source["AA.near.tsv.gz"] = gz("4920000\t1060000\t1")
        source["AA.reg.tsv.gz"] = gz("4920000\t1060000\t6\t300\t1\tNorth\tNet", "4921000\t1060000\t2\t11\t2\tNew\t")
        source["AA.reg.near.tsv.gz"] = gz("4920000\t1060000\t3")
        asked.clear()
        time += ChargerFiles.DAY_MS
        near(f, 49.2, 10.6)
        assertEquals(listOf("index.json", "AA.reg.tsv.gz", "AA.reg.near.tsv.gz"), asked)
        assertEquals(listOf("North" to 6, "New" to 2), near(f, 49.2, 10.6)!!.map { it.name to it.points })
        assertEquals(listOf(Nearby.TOILETS, Nearby.FOOD), near(f, 49.2, 10.6)!!.first().nearby())
        assertEquals("AA", f.stored().single().code)
        // Nothing is loaded twice, also after a new start.
        near(files(), 49.2, 10.6)
        assertEquals(3, asked.size)
        runBlocking { f.delete("AA") }
        assertEquals(emptyList<StoredCountry>(), f.stored())
    }

    @Test fun aRegisterThatIsWithdrawnMakesRoomForTheOldFile() {
        source["AA.reg.tsv.gz"] = gz("4920000\t1060000\t6\t300\t1\tNorth\tNet", "4921000\t1060000\t2\t11\t2\tNew\t")
        val f = start()
        source["index.json"] = withRegister("2026-01-09")
        assertEquals(2, near(f, 49.2, 10.6)!!.size)
        File(dir, "index.json").setLastModified(time)
        // Its stations are gone from the list, the other file is older.
        source["index.json"] = list("2026-01-01", 2, 2)
        time += ChargerFiles.DAY_MS
        near(f, 49.2, 10.6)
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
        assertNull(f.stored().single().file)
    }

    @Test fun afterAnUpdateOfTheAppTheFirstLookHasTheNewFiles() {
        near(start(), 49.2, 10.6)
        File(dir, "index.json").setLastModified(time)
        source["index.json"] = withRegister()
        source["AA.reg.tsv.gz"] = gz("4920000\t1060000\t6\t300\t1\tNorth\tNet", "4921000\t1060000\t2\t11\t2\tNew\t")
        asked.clear()
        assertEquals(1, near(files(), 49.2, 10.6)!!.size)
        assertEquals("the same version waits for the next day", emptyList<String>(), asked)
        // Without an answer the old ones are shown, and a minute later it is tried again.
        offline = true
        val f = files(app = 2)
        assertEquals(1, near(f, 49.2, 10.6)!!.size)
        offline = false
        assertEquals(1, near(f, 49.2, 10.6)!!.size)
        time += ChargerFiles.MINUTE_MS
        asked.clear()
        assertEquals(listOf("North", "New"), near(f, 49.2, 10.6)!!.map { it.name })
        assertEquals(listOf("index.json", "AA.reg.tsv.gz"), asked.take(2))
        // Only once.
        asked.clear()
        near(files(app = 2), 49.2, 10.6)
        assertEquals(emptyList<String>(), asked.filter { ".near." !in it })
    }

    @Test fun aListFromAVersionThatDidNotNoteItselfIsAskedForAtOnce() {
        near(start(), 49.2, 10.6)
        File(dir, "index.json").setLastModified(time)
        File(dir, "index.app").delete()
        source["index.json"] = withRegister()
        source["AA.reg.tsv.gz"] = gz("4920000\t1060000\t6\t300\t1\tNorth\tNet", "4921000\t1060000\t2\t11\t2\tNew\t")
        assertEquals(2, near(files(), 49.2, 10.6)!!.size)
    }

    @Test fun aDeletedCountryComesBackWithTheNewestFile() {
        val f = start()
        near(f, 49.2, 10.6)
        File(dir, "index.json").setLastModified(time)
        source["index.json"] = withRegister()
        source["AA.reg.tsv.gz"] = gz("4920000\t1060000\t6\t300\t1\tNorth\tNet", "4921000\t1060000\t2\t11\t2\tNew\t")
        runBlocking { f.delete("AA") }
        assertEquals(2, near(f, 49.2, 10.6)!!.size)
        assertEquals("AA.reg", f.stored().single().file)
    }

    @Test fun withoutTheFileOfTheRegisterTheOldOneStays() {
        val f = start()
        near(f, 49.2, 10.6)
        File(dir, "index.json").setLastModified(time)
        source["index.json"] = withRegister()
        time += ChargerFiles.DAY_MS
        near(f, 49.2, 10.6)
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
    }

    @Test fun fastStationsComeAlongWhereSlowOnesAreEverywhere() {
        val f = start()
        source["AA.tsv.gz"] = gz(
            *Array(30) { "49200${10 + it}\t1060000\t2\t11\t2\tSlow $it\t" }, "4925000\t1060000\t4\t150\t1\tFast\tNet", "4929000\t1060000\t4\t150\t1\tToo far\tNet",
        )
        val c = Chargers(okhttp3.OkHttpClient(), f)
        assertEquals(10, runBlocking { c.near(49.2, 10.6, radiusKm = 8, limit = 10) }.size)
        val all = runBlocking { c.near(49.2, 10.6, radiusKm = 8, limit = 10, withFast = true) }
        assertEquals(listOf("Slow 9", "Fast"), all.takeLast(2).map { it.name })
        assertEquals(11, all.size)
        assertEquals("Fast", runBlocking { c.near(49.2, 10.6, setOf("Net"), radiusKm = 8, limit = 10, withFast = true) }.first().name)
    }

    @Test fun phonesWithAnOlderListGetWhatIsNearTheNextDay() {
        val f = start()
        near(f, 49.2, 10.6)
        File(dir, "index.json").setLastModified(time)
        source["index.json"] = list("2026-01-01", 2, 2).decodeToString().replace("\"AA\":{", "\"AA\":{\"near\":\"2026-01-02\",").toByteArray()
        source["AA.near.tsv.gz"] = gz("4920000\t1060000\t1")
        asked.clear()
        time += ChargerFiles.DAY_MS
        near(f, 49.2, 10.6)
        assertEquals(listOf("index.json", "AA.near.tsv.gz"), asked)
        assertEquals(listOf(Nearby.TOILETS), near(f, 49.2, 10.6)!!.single().nearby())
        assertEquals(2, asked.size)
    }
}
