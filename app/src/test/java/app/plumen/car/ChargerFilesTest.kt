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

    private fun files() = ChargerFiles(dir, CoroutineScope(Dispatchers.Unconfined), { time }) { name ->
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
        assertEquals(listOf("Border A", "Charging station"), near(f, 49.2, 10.99)!!.map { it.name })
        assertEquals(listOf("AA", "BB"), f.stored().map { it.code })
    }

    @Test fun whereNobodyChargesTheCountryIsStillKnown() {
        // No station in this square: an empty list, not "ask a server".
        assertEquals(emptyList<Charger>(), near(start(), 49.7, 11.7))
        // Far away from any country with a file: a server has to be asked.
        assertNull(near(start(), 31.0, -8.0))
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

    @Test fun renewsOnlyTheCountryInUseAndOnlyWithACompleteFile() {
        val f = start()
        near(f, 49.2, 10.6); near(f, 49.2, 11.7)
        source["index.json"] = list("2026-01-08", 2, 2)
        asked.clear()
        near(f, 49.2, 10.6)
        assertEquals(emptyList<String>(), asked)
        // A week later half a file arrives: the old one stays.
        val whole = source["AA.tsv.gz"]!!
        source["AA.tsv.gz"] = gz("4920000\t1060000\t2\t150\t1\tNorth\tNet")
        File(dir, "index.json").setLastModified(time)
        time += ChargerFiles.WEEK_MS
        assertEquals("North", near(f, 49.2, 10.6)!!.single().name)
        assertEquals(listOf("index.json", "AA.tsv.gz"), asked)
        assertEquals("2026-01-01", f.stored().first { it.code == "AA" }.date)
        // The next search brings it.
        source["AA.tsv.gz"] = whole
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
}
